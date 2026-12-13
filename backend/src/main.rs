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

mod openings;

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
    /// Тот же лучший ход в UCI — для стрелки на доске.
    best_uci: Option<String>,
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
    /// Расстановка (первое поле FEN) после каждого полухода, начиная с исходной —
    /// чтобы листать партию без запросов к бэкенду.
    positions: Vec<String>,
    /// Название дебюта по справочнику.
    opening: Option<&'static str>,
    /// То же на трёх языках: [ru, en, lv].
    opening_names: Option<[&'static str; 3]>,
    /// Итог партии для интерфейса на любом языке: white_wins, black_wins, stalemate,
    /// insufficient, fifty, repetition; null — партия идёт.
    outcome_code: Option<&'static str>,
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
        let mut e = Engine {
            child,
            stdin,
            stdout,
            name: String::new(),
            level: 20,
        };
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
        let hash = std::env::var("STOCKFISH_HASH")
            .ok()
            .and_then(|v| v.parse::<u32>().ok())
            .unwrap_or(256);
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
                return Err(io::Error::new(
                    io::ErrorKind::UnexpectedEof,
                    "Stockfish закрылся",
                ));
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
        self.send(&format!(
            "setoption name Skill Level value {}",
            level.min(20)
        ))?;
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
        Ok(parse_search(&lines))
    }
}

/// Разбирает вывод Stockfish до строки bestmove: лучший ход и оценка именно для него.
fn parse_search(lines: &[String]) -> Search {
    let best = lines
        .last()
        .unwrap()
        .split_whitespace()
        .nth(1)
        .unwrap_or("")
        .to_string();
    let mut top = Score::default();
    let mut by_move: HashMap<String, Score> = HashMap::new();
    for l in lines
        .iter()
        .filter(|l| l.starts_with("info") && l.contains(" score "))
    {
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
            let n: Vec<u32> = w[i..]
                .iter()
                .take(3)
                .filter_map(|v| v.parse().ok())
                .collect();
            if n.len() == 3 {
                sc.wdl = Some([n[0], n[1], n[2]]);
            }
        }
        let multipv = after("multipv")
            .and_then(|i| w.get(i))
            .and_then(|v| v.parse().ok())
            .unwrap_or(1);
        if multipv == 1 {
            top = sc.clone();
        }
        if let Some(m) = after("pv").and_then(|i| w.get(i)) {
            by_move.insert(m.to_string(), sc);
        }
    }
    let sc = by_move.remove(&best).unwrap_or(top);
    Search {
        best,
        cp: sc.cp,
        mate: sc.mate,
        wdl: sc.wdl,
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
        Self::fen(pos)
            .split(' ')
            .take(4)
            .collect::<Vec<_>>()
            .join(" ")
    }

    fn play(&mut self, uci: &str) -> Result<(), String> {
        if self.outcome().is_some() {
            return Err("Партия окончена".into());
        }
        let pos = self.pos().clone();
        let um: UciMove = uci.parse().map_err(|_| format!("Неверный ход: {uci}"))?;
        let m = um
            .to_move(&pos)
            .map_err(|_| format!("Нелегальный ход: {uci}"))?;
        let san = San::from_move(&pos, m.clone()).to_string();
        let next = pos.play(m).map_err(|_| format!("Нелегальный ход: {uci}"))?;
        let suffix = if next.is_checkmate() {
            "#"
        } else if next.is_check() {
            "+"
        } else {
            ""
        };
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

    /// Итог партии кодом (см. State::outcome_code).
    fn outcome_code(&self) -> Option<&'static str> {
        let pos = self.pos();
        if pos.is_checkmate() {
            return Some(if pos.turn() == Color::White {
                "black_wins"
            } else {
                "white_wins"
            });
        }
        if pos.is_stalemate() {
            return Some("stalemate");
        }
        if pos.is_insufficient_material() {
            return Some("insufficient");
        }
        if pos.halfmoves() >= 100 {
            return Some("fifty");
        }
        let key = Self::rep_key(pos);
        if self
            .positions
            .iter()
            .filter(|p| Self::rep_key(p) == key)
            .count()
            >= 3
        {
            return Some("repetition");
        }
        None
    }

    fn outcome(&self) -> Option<String> {
        Some(
            match self.outcome_code()? {
                "white_wins" => "Мат! Победили белые",
                "black_wins" => "Мат! Победили чёрные",
                "stalemate" => "Пат — ничья",
                "insufficient" => "Ничья: недостаточно материала",
                "fifty" => "Ничья по правилу 50 ходов",
                _ => "Ничья: троекратное повторение",
            }
            .into(),
        )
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
        let turn = if pos.turn() == Color::White {
            "white"
        } else {
            "black"
        };
        let status = outcome.clone().unwrap_or_else(|| {
            let who = if pos.turn() == Color::White {
                "белых"
            } else {
                "чёрных"
            };
            if pos.is_check() {
                format!("Шах! Ход {who}")
            } else {
                format!("Ход {who}")
            }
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
            positions: self
                .positions
                .iter()
                .map(|p| Self::fen(p).split(' ').next().unwrap_or("").to_string())
                .collect(),
            opening: openings::name(&self.moves_san),
            opening_names: openings::names(&self.moves_san),
            outcome_code: self.outcome_code(),
        }
    }
}

/// Ожидаемый результат (0..1000) для стороны, которая ходит, по шансам Stockfish.
fn expected(r: &Search) -> i32 {
    match (r.wdl, r.mate) {
        (Some([w, d, _]), _) => (w + d / 2) as i32,
        (None, Some(m)) => {
            if m > 0 {
                1000
            } else {
                0
            }
        }
        _ => 500,
    }
}

/// Оценки позиций в полную силу: FEN → (глубина, результат).
#[derive(Default)]
struct Cache(HashMap<String, (u32, Search)>);

/// Stockfish в полную силу оценивает позицию до глубины `depth`, не дольше `ms`.
/// Если позицию уже считали не мельче — берём из кэша, движок не трогаем.
fn analyse(
    e: &mut Engine,
    cache: &mut Cache,
    fen: &str,
    depth: u32,
    ms: u32,
) -> io::Result<Search> {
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
    game.eval_wdl = r
        .wdl
        .map(|[w, d, l]| if white { [w, d, l] } else { [l, d, w] });
}

/// Разбор: для каждой позиции партии оценка до и после хода.
fn review(
    e: &mut Engine,
    cache: &mut Cache,
    game: &Game,
    depth: u32,
    ms: u32,
) -> io::Result<Vec<Reviewed>> {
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
        let improve = !mark.is_empty() && best[i] != game.moves_uci[i];
        let best_san = improve
            .then(|| {
                let pos = &game.positions[i];
                let um: UciMove = best[i].parse().ok()?;
                let m = um.to_move(pos).ok()?;
                Some(San::from_move(pos, m).to_string())
            })
            .flatten();
        let best_uci = improve.then(|| best[i].clone());
        out.push(Reviewed {
            ply: i,
            san: san.clone(),
            loss,
            mark,
            best: best_san,
            best_uci,
        });
    }
    Ok(out)
}

/// Число производительных ядер (на Apple Silicon — P-ядра), иначе все логические.
/// Переопределяется переменной окружения STOCKFISH_THREADS.
fn engine_threads() -> usize {
    if let Some(n) = std::env::var("STOCKFISH_THREADS")
        .ok()
        .and_then(|v| v.parse().ok())
    {
        return n;
    }
    Command::new("sysctl")
        .args(["-n", "hw.perflevel0.physicalcpu"])
        .output()
        .ok()
        .and_then(|o| String::from_utf8(o.stdout).ok()?.trim().parse().ok())
        .unwrap_or_else(|| {
            std::thread::available_parallelism()
                .map(|n| n.get())
                .unwrap_or(1)
        })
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
                        let r = e
                            .set_level(game.level)
                            .and_then(|_| e.search(&fen, depth, movetime(game.level)));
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
                        let (depth, ms) = if req.cmd == "hint" {
                            (18, 800)
                        } else {
                            (14, 300)
                        };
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
                    Ok(e) => match review(
                        e,
                        &mut cache,
                        &game,
                        req.depth.unwrap_or(14),
                        req.ms.unwrap_or(150),
                    ) {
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
        let name = engine
            .as_ref()
            .map(|e| e.name.as_str())
            .unwrap_or("Stockfish не запущен");
        let json = serde_json::to_string(&game.state(name, error)).unwrap();
        let mut out = stdout.lock();
        let _ = writeln!(out, "{json}");
        let _ = out.flush();
    }
    if let Some(e) = engine.take() {
        e.stop();
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn game(moves: &str) -> Game {
        let mut g = Game::new(10);
        for m in moves.split_whitespace() {
            g.play(m).unwrap_or_else(|e| panic!("{m}: {e}"));
        }
        g
    }

    #[test]
    fn fools_mate() {
        let g = game("f2f3 e7e5 g2g4 d8h4");
        assert_eq!(g.outcome().as_deref(), Some("Мат! Победили чёрные"));
        assert_eq!(g.moves_san.last().unwrap(), "Qh4#");
        let st = g.state("", None);
        assert!(st.game_over && st.legal.is_empty());
    }

    #[test]
    fn castling_is_uci_king_move() {
        let g = game("e2e4 e7e5 g1f3 b8c6 f1c4 f8c5 e1g1");
        assert_eq!(g.moves_san.last().unwrap(), "O-O");
        assert_eq!(g.state("", None).board[63], "");
        assert_eq!(g.state("", None).board[62], "wK");
        assert_eq!(g.state("", None).board[61], "wR");
    }

    #[test]
    fn en_passant() {
        let g = game("e2e4 a7a6 e4e5 d7d5 e5d6");
        let b = g.state("", None).board;
        assert_eq!(b[19], "wP"); // d6
        assert_eq!(b[27], ""); // d5 — пешку сняли
    }

    #[test]
    fn promotion() {
        let g = game("a2a4 b7b5 a4b5 a7a6 b5a6 c8b7 a6b7 b8c6 b7a8q");
        assert_eq!(g.state("", None).board[0], "wQ");
        assert_eq!(g.moves_san.last().unwrap(), "bxa8=Q");
    }

    #[test]
    fn illegal_move_rejected() {
        let mut g = game("e2e4");
        assert!(g.play("e2e4").is_err());
        assert!(g.play("e7e6e").is_err());
        assert_eq!(g.moves_uci.len(), 1);
    }

    #[test]
    fn stalemate() {
        // Пат за 10 ходов (Сэм Лойд).
        let g = game(
            "e2e3 a7a5 d1h5 a8a6 h5a5 h7h5 h2h4 a6h6 a5c7 f7f6 c7d7 e8f7 d7b7 d8d3 b7b8 d3h7 b8c8 f7g6 c8e6",
        );
        assert_eq!(g.outcome().as_deref(), Some("Пат — ничья"));
    }

    #[test]
    fn threefold_repetition() {
        let g = game("g1f3 g8f6 f3g1 f6g8 g1f3 g8f6 f3g1 f6g8");
        assert_eq!(
            g.outcome().as_deref(),
            Some("Ничья: троекратное повторение")
        );
    }

    #[test]
    fn undo_restores_position() {
        let mut g = game("e2e4 e7e5");
        assert!(g.undo_one());
        assert_eq!(g.moves_uci, vec!["e2e4"]);
        assert_eq!(g.pos().turn(), Color::Black);
        assert!(g.undo_one());
        assert!(!g.undo_one());
    }

    #[test]
    fn positions_follow_moves() {
        let st = game("e2e4 e7e5").state("", None);
        assert_eq!(st.positions.len(), 3);
        assert_eq!(
            st.positions[0],
            "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR"
        );
        assert_eq!(
            st.positions[2],
            "rnbqkbnr/pppp1ppp/8/4p3/4P3/8/PPPP1PPP/RNBQKBNR"
        );
    }

    #[test]
    fn opening_names() {
        let name = |m: &str| game(m).state("", None).opening;
        assert_eq!(name(""), None);
        assert_eq!(name("e2e4"), Some("Дебют королевской пешки"));
        assert_eq!(name("e2e4 e7e5 g1f3 b8c6 f1c4"), Some("Итальянская партия"));
        assert_eq!(
            name("e2e4 e7e5 g1f3 b8c6 f1b5 a7a6 b5c6"),
            Some("Испанская партия, разменный вариант")
        );
        // Партия ушла из справочника — остаётся последнее известное название.
        assert_eq!(
            name("e2e4 e7e5 g1f3 f7f5 f3e5 d8f6"),
            Some("Латышский гамбит")
        );
        assert_eq!(
            name("d2d4 g8f6 c2c4 g7g6 b1c3 d7d5"),
            Some("Защита Грюнфельда")
        );
        assert_eq!(
            name("e2e4 c7c5 g1f3 d7d6 d2d4 c5d4 f3d4 g8f6 b1c3 a7a6"),
            Some("Сицилианская защита, вариант Найдорфа")
        );
    }

    /// Каждая строка справочника — законные ходы, а название находится по ней самой.
    #[test]
    fn openings_translated() {
        assert_eq!(openings::untranslated(), Vec::<&str>::new());
        let g = game("e2e4 e7e5 g1f3 f7f5");
        assert_eq!(
            g.state("", None).opening_names,
            Some(["Латышский гамбит", "Latvian Gambit", "Latviešu gambīts"])
        );
        assert_eq!(game("f2f3 e7e5 g2g4 d8h4").outcome_code(), Some("black_wins"));
    }

    #[test]
    fn opening_table_is_legal() {
        for (line, name) in openings::table() {
            let mut pos = Chess::default();
            let mut sans = Vec::new();
            for san in line.split(' ') {
                let m = san
                    .parse::<San>()
                    .unwrap_or_else(|_| panic!("{line}: {san}"))
                    .to_move(&pos)
                    .unwrap_or_else(|_| panic!("{line}: ход {san} невозможен"));
                sans.push(san.to_string());
                pos = pos.play(m).unwrap();
            }
            assert_eq!(openings::name(&sans), Some(*name), "{line}");
        }
    }

    #[test]
    fn engine_search_parses_chosen_move() {
        // Строки Stockfish с MultiPV: оценка должна браться у сыгранного хода, а не у последней строки.
        let lines = [
            "info depth 3 seldepth 3 multipv 1 score cp 50 wdl 100 850 50 nodes 1 pv e2e4 e7e5",
            "info depth 3 seldepth 3 multipv 2 score cp 20 wdl 60 880 60 nodes 1 pv d2d4 d7d5",
            "info depth 3 seldepth 3 multipv 3 score cp -80 lowerbound wdl 10 800 190 nodes 1 pv a2a4 e7e5",
            "info depth 3 seldepth 3 multipv 3 score cp -90 wdl 5 790 205 nodes 1 pv g2g4 d7d5",
            "bestmove d2d4 ponder d7d5",
        ];
        let r = parse_search(&lines.iter().map(|s| s.to_string()).collect::<Vec<_>>());
        assert_eq!(r.best, "d2d4");
        assert_eq!(r.cp, Some(20));
        assert_eq!(r.wdl, Some([60, 880, 60]));
    }
}
