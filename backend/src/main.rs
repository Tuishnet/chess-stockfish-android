//! Шахматный бэкенд: правила игры (shakmaty) + связь со Stockfish по UCI.
//!
//! Протокол с интерфейсом: по одной JSON-команде на строку в stdin,
//! по одному JSON-состоянию на строку в stdout.
//!   {"cmd":"new","level":10}       новая партия, сила движка 0..20
//!   {"cmd":"move","uci":"e2e4"}    ход игрока
//!   {"cmd":"engine"}               ход Stockfish
//!   {"cmd":"analyze"}              оценить позицию (шансы), не делая хода
//!   {"cmd":"undo","count":2}       отменить N полуходов (по умолчанию 2)
//!   {"cmd":"level","level":5}      сменить силу без новой партии
//!   {"cmd":"load","level":10,"moves":["e2e4",...]}  восстановить сохранённую партию
//!   {"cmd":"hint"}                 лучший ход для стороны, которая ходит (поле hint)
//!   {"cmd":"review"}               разбор партии: ошибки каждого хода (поле review)
//!
//! Экономия: оценка, подсказка и разбор считаются в полную силу, но до нужной
//! глубины ("depth"), а время "ms" — лишь верхний предел. Результаты по позициям
//! кэшируются: после отмены хода или для разбора они не считаются заново.
//!
//! Stockfish запускается только когда нужен (ход, оценка, подсказка, разбор)
//! или когда "new"/"load" пришли с "need":true; "need":false выгружает его.

use serde::{Deserialize, Serialize};
use shakmaty::fen::Fen;
use shakmaty::san::San;
use shakmaty::uci::UciMove;
use shakmaty::{CastlingMode, Chess, Color, EnPassantMode, Position, Role, Square};
use std::collections::HashMap;
use std::io::{self, BufRead, BufReader, Write};
use std::process::{Child, ChildStdin, ChildStdout, Command, Stdio};

#[derive(Deserialize)]
struct Request {
    cmd: String,
    uci: Option<String>,
    level: Option<u8>,
    count: Option<usize>,
    /// Для "new"/"load": нужен ли в этой партии Stockfish. false — выгрузить его,
    /// true — запустить сразу. Иначе он запускается при первой необходимости.
    need: Option<bool>,
    /// Предел времени в мс для команд "analyze", "hint", "review".
    ms: Option<u32>,
    /// Глубина расчёта для команд "analyze", "hint", "review".
    depth: Option<u32>,
    moves: Option<Vec<String>>,
}

/// Оценка одного хода при разборе партии.
#[derive(Serialize, Clone)]
struct Reviewed {
    /// Номер полухода (0 — первый ход белых).
    ply: usize,
    san: String,
    /// Насколько упали шансы сходившего (ожидаемый результат 0..100).
    loss: u32,
    /// "??" зевок, "?" ошибка, "?!" неточность, "" — нормальный ход.
    mark: &'static str,
    /// Лучший ход по мнению Stockfish (SAN), если сыгранный был хуже.
    best: Option<String>,
}

#[derive(Serialize)]
struct State {
    /// 64 клетки от a8 до h1 (как читается доска сверху), "" — пусто, иначе "wK", "bp" и т. п.
    board: Vec<String>,
    turn: &'static str,
    legal: Vec<String>,
    last_move: Option<String>,
    history: Vec<String>,
    status: String,
    game_over: bool,
    in_check: bool,
    /// Оценка позиции в сантипешках с точки зрения белых (после хода движка).
    eval_cp: Option<i32>,
    /// Мат через N ходов (+ белым, − чёрным).
    eval_mate: Option<i32>,
    /// Шансы по оценке Stockfish, в промилле: [победа белых, ничья, победа чёрных].
    eval_wdl: Option<[u32; 3]>,
    fen: String,
    error: Option<String>,
    engine: String,
    /// Подсказка: лучший ход в UCI (только в ответ на "hint").
    hint: Option<String>,
    /// Разбор партии (только в ответ на "review").
    review: Option<Vec<Reviewed>>,
    /// Все ходы партии в UCI — для сохранения.
    moves: Vec<String>,
}

struct Engine {
    child: Child,
    /// Текущий Skill Level — чтобы не переключать его зря.
    level: u8,
    stdin: ChildStdin,
    stdout: BufReader<ChildStdout>,
    name: String,
}

impl Engine {
    fn start() -> io::Result<Engine> {
        let path = std::env::var("STOCKFISH_PATH").ok().unwrap_or_else(|| {
            ["/opt/homebrew/bin/stockfish", "/usr/local/bin/stockfish"]
                .into_iter()
                .find(|p| std::path::Path::new(p).exists())
                .unwrap_or("stockfish")
                .to_string()
        });
        let mut child = Command::new(path)
            .stdin(Stdio::piped())
            .stdout(Stdio::piped())
            .stderr(Stdio::null())
            .spawn()?;
        let stdin = child.stdin.take().unwrap();
        let stdout = BufReader::new(child.stdout.take().unwrap());
        let max_threads = engine_threads();
        let mut e = Engine { child, stdin, stdout, name: String::new(), level: 20 };
        e.send("uci")?;
        for line in e.read_until("uciok")? {
            if let Some(n) = line.strip_prefix("id name ") {
                e.name = n.to_string();
            }
        }
        // Все производительные ядра и кэш 256 МБ (по умолчанию было 1 поток и 16 МБ).
        // На телефоне приложение задаёт STOCKFISH_THREADS и STOCKFISH_HASH само.
        // Число потоков потом не меняем: смена Threads стирает память позиций Stockfish.
        e.send(&format!("setoption name Threads value {max_threads}"))?;
        let hash = std::env::var("STOCKFISH_HASH").ok().and_then(|v| v.parse::<u32>().ok()).unwrap_or(256);
        e.send(&format!("setoption name Hash value {hash}"))?;
        // Шансы на победу/ничью/поражение в строках info (wdl W D L, в промилле).
        e.send("setoption name UCI_ShowWDL value true")?;
        e.send("isready")?;
        e.read_until("readyok")?;
        Ok(e)
    }

    /// Остановить Stockfish и освободить его память.
    fn stop(mut self) {
        let _ = self.send("quit");
        let _ = self.child.wait();
    }

    fn send(&mut self, s: &str) -> io::Result<()> {
        writeln!(self.stdin, "{s}")?;
        self.stdin.flush()
    }

    fn read_until(&mut self, prefix: &str) -> io::Result<Vec<String>> {
        let mut lines = Vec::new();
        loop {
            let mut line = String::new();
            if self.stdout.read_line(&mut line)? == 0 {
                return Err(io::Error::new(io::ErrorKind::UnexpectedEof, "Stockfish закрылся"));
            }
            let line = line.trim_end().to_string();
            let done = line.starts_with(prefix);
            lines.push(line);
            if done {
                return Ok(lines);
            }
        }
    }

    fn new_game(&mut self) -> io::Result<()> {
        self.send("ucinewgame")?;
        self.send("isready")?;
        self.read_until("readyok")?;
        Ok(())
    }

    fn set_level(&mut self, level: u8) -> io::Result<()> {
        let level = level.min(20);
        if level == self.level {
            return Ok(());
        }
        self.level = level;
        self.send(&format!("setoption name Skill Level value {}", level.min(20)))?;
        self.send("isready")?;
        self.read_until("readyok")?;
        Ok(())
    }

    /// Ищет ход до глубины `depth` (если задана), но не дольше `movetime_ms`.
    /// Оценка — с точки зрения стороны, которая ходит, и именно для выбранного хода:
    /// на слабых уровнях Stockfish смотрит 4 варианта и нарочно играет не лучший.
    fn search(&mut self, fen: &str, depth: Option<u32>, movetime_ms: u32) -> io::Result<Search> {
        // Кэш между ходами не очищаем: движок переиспользует расчёты прошлого хода.
        self.send(&format!("position fen {fen}"))?;
        match depth {
            Some(d) => self.send(&format!("go depth {d} movetime {movetime_ms}"))?,
            None => self.send(&format!("go movetime {movetime_ms}"))?,
        }
        let lines = self.read_until("bestmove")?;
        let best = lines.last().unwrap().split_whitespace().nth(1).unwrap_or("").to_string();
        let mut top = Score::default();
        let mut by_move: HashMap<String, Score> = HashMap::new();
        for l in lines.iter().filter(|l| l.starts_with("info") && l.contains(" score ")) {
            if l.contains(" lowerbound") || l.contains(" upperbound") {
                continue; // неточная оценка посреди перебора
            }
            let w: Vec<&str> = l.split_whitespace().collect();
            let after = |key: &str| w.iter().position(|x| *x == key).map(|i| i + 1);
            let mut sc = Score::default();
            if let Some(i) = after("score") {
                match (w.get(i), w.get(i + 1).and_then(|v| v.parse().ok())) {
                    (Some(&"cp"), Some(v)) => sc.cp = Some(v),
                    (Some(&"mate"), Some(v)) => sc.mate = Some(v),
                    _ => {}
                }
            }
            if let Some(i) = after("wdl") {
                let n: Vec<u32> = w[i..].iter().take(3).filter_map(|v| v.parse().ok()).collect();
                if n.len() == 3 {
                    sc.wdl = Some([n[0], n[1], n[2]]);
                }
            }
            let multipv = after("multipv").and_then(|i| w.get(i)).and_then(|v| v.parse().ok()).unwrap_or(1);
            if multipv == 1 {
                top = sc.clone();
            }
            if let Some(m) = after("pv").and_then(|i| w.get(i)) {
                by_move.insert(m.to_string(), sc);
            }
        }
        let sc = by_move.remove(&best).unwrap_or(top);
        Ok(Search { best, cp: sc.cp, mate: sc.mate, wdl: sc.wdl })
    }
}

#[derive(Clone, Default)]
struct Score {
    cp: Option<i32>,
    mate: Option<i32>,
    wdl: Option<[u32; 3]>,
}

#[derive(Clone)]
struct Search {
    best: String,
    cp: Option<i32>,
    mate: Option<i32>,
    wdl: Option<[u32; 3]>,
}

struct Game {
    positions: Vec<Chess>,
    moves_uci: Vec<String>,
    moves_san: Vec<String>,
    level: u8,
    eval_cp: Option<i32>,
    eval_mate: Option<i32>,
    eval_wdl: Option<[u32; 3]>,
    hint: Option<String>,
    review: Option<Vec<Reviewed>>,
}

impl Game {
    fn new(level: u8) -> Game {
        Game {
            positions: vec![Chess::default()],
            moves_uci: vec![],
            moves_san: vec![],
            level,
            eval_cp: None,
            eval_mate: None,
            eval_wdl: None,
            hint: None,
            review: None,
        }
    }

    fn pos(&self) -> &Chess {
        self.positions.last().unwrap()
    }

    fn fen(pos: &Chess) -> String {
        Fen::from_position(pos, EnPassantMode::Legal).to_string()
    }

    /// Ключ для троекратного повторения: расстановка, очередь, рокировки, взятие на проходе.
    fn rep_key(pos: &Chess) -> String {
        Self::fen(pos).split(' ').take(4).collect::<Vec<_>>().join(" ")
    }

    fn play(&mut self, uci: &str) -> Result<(), String> {
        if self.outcome().is_some() {
            return Err("Партия окончена".into());
        }
        let pos = self.pos().clone();
        let um: UciMove = uci.parse().map_err(|_| format!("Неверный ход: {uci}"))?;
        let m = um.to_move(&pos).map_err(|_| format!("Нелегальный ход: {uci}"))?;
        let san = San::from_move(&pos, m.clone()).to_string();
        let next = pos.play(m).map_err(|_| format!("Нелегальный ход: {uci}"))?;
        let suffix = if next.is_checkmate() { "#" } else if next.is_check() { "+" } else { "" };
        self.moves_san.push(format!("{san}{suffix}"));
        self.moves_uci.push(uci.to_string());
        self.positions.push(next);
        Ok(())
    }

    fn undo_one(&mut self) -> bool {
        if self.positions.len() > 1 {
            self.positions.pop();
            self.moves_uci.pop();
            self.moves_san.pop();
            true
        } else {
            false
        }
    }

    fn outcome(&self) -> Option<String> {
        let pos = self.pos();
        if pos.is_checkmate() {
            let winner = if pos.turn() == Color::White { "чёрные" } else { "белые" };
            return Some(format!("Мат! Победили {winner}"));
        }
        if pos.is_stalemate() {
            return Some("Пат — ничья".into());
        }
        if pos.is_insufficient_material() {
            return Some("Ничья: недостаточно материала".into());
        }
        if pos.halfmoves() >= 100 {
            return Some("Ничья по правилу 50 ходов".into());
        }
        let key = Self::rep_key(pos);
        if self.positions.iter().filter(|p| Self::rep_key(p) == key).count() >= 3 {
            return Some("Ничья: троекратное повторение".into());
        }
        None
    }

    fn state(&self, engine: &str, error: Option<String>) -> State {
        let pos = self.pos();
        let board = (0..64)
            .map(|i| {
                let (file, rank) = (i % 8, 7 - i / 8);
                let sq = Square::from_coords(shakmaty::File::new(file), shakmaty::Rank::new(rank));
                match pos.board().piece_at(sq) {
                    None => String::new(),
                    Some(p) => {
                        let c = if p.color == Color::White { 'w' } else { 'b' };
                        let r = match p.role {
                            Role::King => 'K',
                            Role::Queen => 'Q',
                            Role::Rook => 'R',
                            Role::Bishop => 'B',
                            Role::Knight => 'N',
                            Role::Pawn => 'P',
                        };
                        format!("{c}{r}")
                    }
                }
            })
            .collect();
        let outcome = self.outcome();
        let legal = if outcome.is_some() {
            vec![]
        } else {
            pos.legal_moves()
                .iter()
                .map(|m| m.to_uci(CastlingMode::Standard).to_string())
                .collect()
        };
        let turn = if pos.turn() == Color::White { "white" } else { "black" };
        let status = outcome.clone().unwrap_or_else(|| {
            let who = if pos.turn() == Color::White { "белых" } else { "чёрных" };
            if pos.is_check() { format!("Шах! Ход {who}") } else { format!("Ход {who}") }
        });
        State {
            board,
            turn,
            legal,
            last_move: self.moves_uci.last().cloned(),
            history: self.moves_san.clone(),
            status,
            game_over: outcome.is_some(),
            in_check: pos.is_check(),
            eval_cp: self.eval_cp,
            eval_mate: self.eval_mate,
            eval_wdl: self.eval_wdl,
            fen: Self::fen(pos),
            error,
            engine: engine.to_string(),
            hint: self.hint.clone(),
            review: self.review.clone(),
            moves: self.moves_uci.clone(),
        }
    }
}

/// Ожидаемый результат (0..1000) для стороны, которая ходит, по шансам Stockfish.
fn expected(r: &Search) -> i32 {
    match (r.wdl, r.mate) {
        (Some([w, d, _]), _) => (w + d / 2) as i32,
        (None, Some(m)) => if m > 0 { 1000 } else { 0 },
        _ => 500,
    }
}

/// Оценки позиций в полную силу: FEN → (глубина, результат).
#[derive(Default)]
struct Cache(HashMap<String, (u32, Search)>);

/// Stockfish в полную силу оценивает позицию до глубины `depth`, не дольше `ms`.
/// Если позицию уже считали не мельче — берём из кэша, движок не трогаем.
fn analyse(e: &mut Engine, cache: &mut Cache, fen: &str, depth: u32, ms: u32) -> io::Result<Search> {
    if let Some((d, r)) = cache.0.get(fen) {
        if *d >= depth {
            return Ok(r.clone());
        }
    }
    e.set_level(20)?;
    let r = e.search(fen, Some(depth), ms)?;
    if cache.0.len() > 5000 {
        cache.0.clear();
    }
    cache.0.insert(fen.to_string(), (depth, r.clone()));
    Ok(r)
}

/// Записывает оценку текущей позиции в состояние партии — с точки зрения белых.
fn set_eval(game: &mut Game, r: &Search) {
    let white = game.pos().turn() == Color::White;
    let sign = if white { 1 } else { -1 };
    game.eval_cp = r.cp.map(|v| v * sign);
    game.eval_mate = r.mate.map(|v| v * sign);
    game.eval_wdl = r.wdl.map(|[w, d, l]| if white { [w, d, l] } else { [l, d, w] });
}

/// Разбор: для каждой позиции партии оценка до и после хода.
fn review(e: &mut Engine, cache: &mut Cache, game: &Game, depth: u32, ms: u32) -> io::Result<Vec<Reviewed>> {
    // exp[i] — ожидаемый результат для стороны, которая ходит в позиции i.
    let mut exp = Vec::new();
    let mut best = Vec::new();
    for pos in &game.positions {
        if pos.is_checkmate() {
            exp.push(0);
            best.push(String::new());
        } else if pos.is_stalemate() || pos.is_insufficient_material() {
            exp.push(500);
            best.push(String::new());
        } else {
            let r = analyse(e, cache, &Game::fen(pos), depth, ms)?;
            exp.push(expected(&r));
            best.push(r.best);
        }
    }
    let mut out = Vec::new();
    for (i, san) in game.moves_san.iter().enumerate() {
        let before = exp[i];
        let after = 1000 - exp[i + 1];
        let loss = (before - after).max(0) as u32 / 10;
        let mark = match loss {
            20.. => "??",
            10.. => "?",
            5.. => "?!",
            _ => "",
        };
        let best_san = (!mark.is_empty() && best[i] != game.moves_uci[i])
            .then(|| {
                let pos = &game.positions[i];
                let um: UciMove = best[i].parse().ok()?;
                let m = um.to_move(pos).ok()?;
                Some(San::from_move(pos, m).to_string())
            })
            .flatten();
        out.push(Reviewed { ply: i, san: san.clone(), loss, mark, best: best_san });
    }
    Ok(out)
}

/// Число производительных ядер (на Apple Silicon — P-ядра), иначе все логические.
/// Переопределяется переменной окружения STOCKFISH_THREADS.
fn engine_threads() -> usize {
    if let Some(n) = std::env::var("STOCKFISH_THREADS").ok().and_then(|v| v.parse().ok()) {
        return n;
    }
    Command::new("sysctl")
        .args(["-n", "hw.perflevel0.physicalcpu"])
        .output()
        .ok()
        .and_then(|o| String::from_utf8(o.stdout).ok()?.trim().parse().ok())
        .unwrap_or_else(|| std::thread::available_parallelism().map(|n| n.get()).unwrap_or(1))
}

/// Время на ход растёт с уровнем: 0 → 50 мс, 20 → 2 с.
fn movetime(level: u8) -> u32 {
    50 + level.min(20) as u32 * 100 - if level >= 20 { 50 } else { 0 }
}

/// Запускает Stockfish при первой необходимости — сразу с уровнем текущей партии.
fn ensure(engine: &mut Option<Engine>, level: u8) -> Result<&mut Engine, String> {
    if engine.is_none() {
        let mut e = Engine::start().map_err(|e| format!("Stockfish не запустился: {e}"))?;
        e.set_level(level).map_err(|e| e.to_string())?;
        *engine = Some(e);
    }
    Ok(engine.as_mut().unwrap())
}

/// Учитывает "need" из "new"/"load": выгрузить или заранее запустить Stockfish.
fn apply_need(engine: &mut Option<Engine>, need: Option<bool>, level: u8) -> Option<String> {
    match need {
        Some(false) => {
            if let Some(e) = engine.take() {
                e.stop();
            }
            None
        }
        Some(true) => ensure(engine, level).err(),
        None => None,
    }
}

fn main() {
    let mut engine: Option<Engine> = None;
    let mut cache = Cache::default();
    let mut game = Game::new(10);
    let stdout = io::stdout();
    for line in io::stdin().lock().lines() {
        let Ok(line) = line else { break };
        if line.trim().is_empty() {
            continue;
        }
        let mut error = None;
        game.hint = None;
        game.review = None;
        match serde_json::from_str::<Request>(&line) {
            Err(e) => error = Some(format!("Плохая команда: {e}")),
            Ok(req) => match req.cmd.as_str() {
                "new" | "level" | "load" => {
                    let level = req.level.unwrap_or(game.level).min(20);
                    if req.cmd != "level" {
                        game = Game::new(level);
                        if let Some(e) = engine.as_mut() {
                            let _ = e.new_game();
                        }
                    }
                    game.level = level;
                    if let Some(e) = engine.as_mut() {
                        if let Err(err) = e.set_level(level) {
                            error = Some(err.to_string());
                        }
                    }
                    if let Some(err) = apply_need(&mut engine, req.need, level) {
                        error = Some(err);
                    }
                    if req.cmd == "load" {
                        for m in req.moves.unwrap_or_default() {
                            if let Err(e) = game.play(&m) {
                                error = Some(e);
                                break;
                            }
                        }
                    }
                }
                "move" => {
                    if let Err(e) = game.play(req.uci.as_deref().unwrap_or("")) {
                        error = Some(e);
                    }
                }
                // Дальше нужен Stockfish: партия окончена — считать нечего.
                "engine" | "analyze" | "hint" if game.outcome().is_some() => {}
                "engine" | "analyze" | "hint" | "review" => match ensure(&mut engine, game.level) {
                    Err(err) => error = Some(err),
                    // Ход Stockfish. На слабых уровнях он выбирает ход ровно на глубине
                    // «уровень + 1» — дальше считать незачем, ход от этого не изменится.
                    Ok(e) if req.cmd == "engine" => {
                        let fen = Game::fen(game.pos());
                        let depth = (game.level < 20).then(|| game.level as u32 + 1);
                        let r = e.set_level(game.level).and_then(|_| e.search(&fen, depth, movetime(game.level)));
                        match r {
                            Err(err) => error = Some(err.to_string()),
                            Ok(r) => {
                                if let Err(err) = game.play(&r.best) {
                                    error = Some(err);
                                }
                            }
                        }
                    }
                    // Оценка и подсказка — в полную силу, из кэша, если позицию уже считали.
                    Ok(e) if req.cmd != "review" => {
                        let fen = Game::fen(game.pos());
                        let (depth, ms) = if req.cmd == "hint" { (18, 800) } else { (14, 300) };
                        let depth = req.depth.unwrap_or(depth);
                        match analyse(e, &mut cache, &fen, depth, req.ms.unwrap_or(ms)) {
                            Err(err) => error = Some(err.to_string()),
                            Ok(r) => {
                                set_eval(&mut game, &r);
                                if req.cmd == "hint" {
                                    game.hint = Some(r.best);
                                }
                            }
                        }
                    }
                    Ok(e) => match review(e, &mut cache, &game, req.depth.unwrap_or(14), req.ms.unwrap_or(150)) {
                        Ok(r) => game.review = Some(r),
                        Err(err) => error = Some(err.to_string()),
                    },
                },
                "undo" => {
                    // По умолчанию откатываем ответ движка и ход игрока.
                    for _ in 0..req.count.unwrap_or(2) {
                        game.undo_one();
                    }
                    game.eval_cp = None;
                    game.eval_mate = None;
                    game.eval_wdl = None;
                }
                "state" => {}
                other => error = Some(format!("Неизвестная команда: {other}")),
            },
        }
        let name = engine.as_ref().map(|e| e.name.as_str()).unwrap_or("Stockfish не запущен");
        let json = serde_json::to_string(&game.state(name, error)).unwrap();
        let mut out = stdout.lock();
        let _ = writeln!(out, "{json}");
        let _ = out.flush();
    }
    if let Some(e) = engine.take() {
        e.stop();
    }
}
