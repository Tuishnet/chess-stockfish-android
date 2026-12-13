//! Справочник дебютов: ходы в SAN (без знаков шаха) → русское название.
//! Название партии — у самой длинной строки, все ходы которой совпали с началом партии.

const OPENINGS: &[(&str, &str)] = &[
    // Первые ходы
    ("e4", "Дебют королевской пешки"),
    ("d4", "Дебют ферзевой пешки"),
    ("c4", "Английское начало"),
    ("Nf3", "Дебют Рети"),
    ("f4", "Дебют Берда"),
    ("b3", "Дебют Ларсена"),
    ("b4", "Дебют Сокольского"),
    ("f4 e5", "Гамбит Фрома"),
    // Открытые дебюты: 1. e4 e5
    ("e4 e5", "Открытая игра"),
    ("e4 e5 Nf3 Nc6 Bc4", "Итальянская партия"),
    ("e4 e5 Nf3 Nc6 Bc4 Bc5", "Итальянская партия, Джуоко пиано"),
    (
        "e4 e5 Nf3 Nc6 Bc4 Bc5 c3",
        "Итальянская партия, Джуоко пиано",
    ),
    (
        "e4 e5 Nf3 Nc6 Bc4 Bc5 c3 Nf6 d3",
        "Итальянская партия, Джуоко пианиссимо",
    ),
    (
        "e4 e5 Nf3 Nc6 Bc4 Bc5 d3",
        "Итальянская партия, Джуоко пианиссимо",
    ),
    ("e4 e5 Nf3 Nc6 Bc4 Bc5 b4", "Гамбит Эванса"),
    ("e4 e5 Nf3 Nc6 Bc4 Nf6", "Защита двух коней"),
    (
        "e4 e5 Nf3 Nc6 Bc4 Nf6 Ng5",
        "Защита двух коней, вариант с Кg5",
    ),
    ("e4 e5 Nf3 Nc6 Bc4 Be7", "Венгерская защита"),
    ("e4 e5 Nf3 Nc6 Bb5", "Испанская партия"),
    ("e4 e5 Nf3 Nc6 Bb5 a6", "Испанская партия"),
    (
        "e4 e5 Nf3 Nc6 Bb5 a6 Bxc6",
        "Испанская партия, разменный вариант",
    ),
    (
        "e4 e5 Nf3 Nc6 Bb5 a6 Ba4 Nf6 O-O Be7",
        "Испанская партия, закрытый вариант",
    ),
    (
        "e4 e5 Nf3 Nc6 Bb5 a6 Ba4 Nf6 O-O Nxe4",
        "Испанская партия, открытый вариант",
    ),
    (
        "e4 e5 Nf3 Nc6 Bb5 Nf6",
        "Испанская партия, берлинская защита",
    ),
    ("e4 e5 Nf3 Nc6 Bb5 f5", "Испанская партия, гамбит Шлимана"),
    ("e4 e5 Nf3 Nc6 d4", "Шотландская партия"),
    ("e4 e5 Nf3 Nc6 d4 exd4 Bc4", "Шотландский гамбит"),
    ("e4 e5 Nf3 Nc6 d4 exd4 c3", "Гамбит Гёринга"),
    ("e4 e5 Nf3 Nc6 Nc3", "Дебют трёх коней"),
    ("e4 e5 Nf3 Nc6 Nc3 Nf6", "Дебют четырёх коней"),
    ("e4 e5 Nf3 Nc6 c3", "Дебют Понциани"),
    ("e4 e5 Nf3 Nf6", "Русская партия"),
    ("e4 e5 Nf3 d6", "Защита Филидора"),
    ("e4 e5 Nf3 f6", "Защита Дамиано"),
    ("e4 e5 Nf3 f5", "Латышский гамбит"),
    ("e4 e5 f4", "Королевский гамбит"),
    ("e4 e5 f4 exf4", "Королевский гамбит, принятый"),
    ("e4 e5 f4 Bc5", "Королевский гамбит, отказанный"),
    ("e4 e5 f4 d5", "Контргамбит Фалькбеера"),
    ("e4 e5 Nc3", "Венская партия"),
    ("e4 e5 Bc4", "Дебют слона"),
    ("e4 e5 d4", "Центральный дебют"),
    ("e4 e5 d4 exd4 c3", "Северный гамбит"),
    // Полуоткрытые дебюты
    ("e4 c5", "Сицилианская защита"),
    (
        "e4 c5 Nf3 d6 d4 cxd4 Nxd4 Nf6 Nc3 a6",
        "Сицилианская защита, вариант Найдорфа",
    ),
    (
        "e4 c5 Nf3 d6 d4 cxd4 Nxd4 Nf6 Nc3 g6",
        "Сицилианская защита, вариант дракона",
    ),
    (
        "e4 c5 Nf3 d6 d4 cxd4 Nxd4 Nf6 Nc3 Nc6",
        "Сицилианская защита, классический вариант",
    ),
    (
        "e4 c5 Nf3 d6 d4 cxd4 Nxd4 Nf6 Nc3 e6",
        "Сицилианская защита, схевенингенский вариант",
    ),
    (
        "e4 c5 Nf3 Nc6 d4 cxd4 Nxd4 Nf6 Nc3 e5",
        "Сицилианская защита, вариант Свешникова",
    ),
    (
        "e4 c5 Nf3 e6 d4 cxd4 Nxd4 a6",
        "Сицилианская защита, вариант Паульсена",
    ),
    (
        "e4 c5 Nf3 e6 d4 cxd4 Nxd4 Nc6",
        "Сицилианская защита, вариант Тайманова",
    ),
    (
        "e4 c5 Nf3 Nc6 Bb5",
        "Сицилианская защита, вариант Россолимо",
    ),
    (
        "e4 c5 Nf3 d6 Bb5",
        "Сицилианская защита, московский вариант",
    ),
    ("e4 c5 c3", "Сицилианская защита, вариант Алапина"),
    ("e4 c5 Nc3", "Сицилианская защита, закрытый вариант"),
    ("e4 c5 f4", "Сицилианская защита, атака Гран-при"),
    ("e4 c5 d4 cxd4 c3", "Сицилианская защита, гамбит Смит-Морра"),
    ("e4 e6", "Французская защита"),
    (
        "e4 e6 d4 d5 Nc3 Bb4",
        "Французская защита, вариант Винавера",
    ),
    (
        "e4 e6 d4 d5 Nc3 Nf6",
        "Французская защита, классический вариант",
    ),
    (
        "e4 e6 d4 d5 Nc3 dxe4",
        "Французская защита, вариант Рубинштейна",
    ),
    ("e4 e6 d4 d5 Nd2", "Французская защита, вариант Тарраша"),
    ("e4 e6 d4 d5 e5", "Французская защита, вариант продвижения"),
    ("e4 e6 d4 d5 exd5", "Французская защита, разменный вариант"),
    ("e4 c6", "Защита Каро — Канн"),
    ("e4 c6 d4 d5 e5", "Защита Каро — Канн, вариант продвижения"),
    ("e4 c6 d4 d5 exd5", "Защита Каро — Канн, разменный вариант"),
    (
        "e4 c6 d4 d5 exd5 cxd5 c4",
        "Защита Каро — Канн, атака Панова",
    ),
    (
        "e4 c6 d4 d5 Nc3 dxe4 Nxe4 Bf5",
        "Защита Каро — Канн, классический вариант",
    ),
    ("e4 d5", "Скандинавская защита"),
    ("e4 Nf6", "Защита Алехина"),
    ("e4 d6", "Защита Пирца — Уфимцева"),
    ("e4 g6", "Современная защита"),
    ("e4 Nc6", "Защита Нимцовича (1…Кc6)"),
    ("e4 b6", "Защита Оуэна"),
    // Закрытые дебюты: 1. d4
    ("d4 d5", "Дебют ферзевой пешки"),
    ("d4 d5 c4", "Ферзевый гамбит"),
    ("d4 d5 c4 dxc4", "Ферзевый гамбит, принятый"),
    ("d4 d5 c4 e6", "Ферзевый гамбит, отказанный"),
    ("d4 d5 c4 e6 Nc3 c5", "Защита Тарраша"),
    ("d4 d5 c4 c6", "Славянская защита"),
    ("d4 d5 c4 c6 Nf3 Nf6 Nc3 e6", "Полуславянская защита"),
    ("d4 d5 c4 c6 Nc3 Nf6 Nf3 e6", "Полуславянская защита"),
    ("d4 d5 c4 e5", "Контргамбит Альбина"),
    ("d4 d5 c4 Nc6", "Защита Чигорина"),
    ("d4 d5 Bf4", "Лондонская система"),
    ("d4 d5 Nf3 Nf6 Bf4", "Лондонская система"),
    ("d4 Nf6 Bf4", "Лондонская система"),
    ("d4 Nf6 Nf3 d5 Bf4", "Лондонская система"),
    ("d4 d5 e4", "Гамбит Блэкмара — Димера"),
    ("d4 Nf6", "Индийская защита"),
    ("d4 Nf6 Bg5", "Атака Тромповского"),
    ("d4 Nf6 c4 e6 Nc3 Bb4", "Защита Нимцовича"),
    ("d4 Nf6 c4 e6 Nf3 b6", "Новоиндийская защита"),
    ("d4 Nf6 c4 e6 g3", "Каталонское начало"),
    ("d4 Nf6 c4 e6 Nf3 d5 g3", "Каталонское начало"),
    ("d4 Nf6 c4 e6 Nc3 d5", "Ферзевый гамбит, отказанный"),
    ("d4 Nf6 c4 g6", "Староиндийская защита"),
    ("d4 Nf6 c4 g6 Nc3 Bg7 e4 d6", "Староиндийская защита"),
    ("d4 Nf6 c4 g6 Nc3 d5", "Защита Грюнфельда"),
    ("d4 Nf6 c4 c5 d5", "Защита Бенони"),
    ("d4 Nf6 c4 c5 d5 b5", "Волжский гамбит"),
    ("d4 Nf6 c4 e5", "Будапештский гамбит"),
    ("d4 f5", "Голландская защита"),
    (
        "d4 f5 c4 Nf6 g3 g6",
        "Голландская защита, ленинградский вариант",
    ),
    ("d4 c5", "Защита Бенони"),
    ("d4 e5", "Гамбит Энглунда"),
    ("d4 g6", "Современная защита"),
    // Английское начало
    ("c4 e5", "Английское начало, сицилианский вариант"),
    ("c4 c5", "Английское начало, симметричный вариант"),
    ("c4 Nf6", "Английское начало"),
    ("Nf3 d5 c4", "Дебют Рети"),
];

/// Весь справочник — для проверки в тестах.
#[cfg(test)]
pub fn table() -> &'static [(&'static str, &'static str)] {
    OPENINGS
}

/// Название дебюта по ходам партии в SAN (знаки шаха и мата не учитываются).
pub fn name(moves: &[String]) -> Option<&'static str> {
    let played: Vec<&str> = moves
        .iter()
        .map(|m| m.trim_end_matches(['+', '#']))
        .collect();
    OPENINGS
        .iter()
        .filter_map(|(line, name)| {
            let line: Vec<&str> = line.split(' ').collect();
            (line.len() <= played.len() && line[..] == played[..line.len()])
                .then_some((line.len(), *name))
        })
        .max_by_key(|(len, _)| *len)
        .map(|(_, name)| name)
}

/// Названия дебютов на английском и латышском: (русское, английское, латышское).
const TRANSLATIONS: &[(&str, &str, &str)] = &[
    ("Английское начало", "English Opening", "Angļu atklātne"),
    ("Английское начало, симметричный вариант", "English Opening, Symmetrical Variation", "Angļu atklātne, simetriskais variants"),
    ("Английское начало, сицилианский вариант", "English Opening, Reversed Sicilian", "Angļu atklātne, sicīliešu variants"),
    ("Атака Тромповского", "Trompowsky Attack", "Trompovska uzbrukums"),
    ("Будапештский гамбит", "Budapest Gambit", "Budapeštas gambīts"),
    ("Венгерская защита", "Hungarian Defence", "Ungāru aizsardzība"),
    ("Венская партия", "Vienna Game", "Vīnes partija"),
    ("Волжский гамбит", "Benko Gambit", "Volgas gambīts"),
    ("Гамбит Блэкмара — Димера", "Blackmar–Diemer Gambit", "Blekmāra–Dīmera gambīts"),
    ("Гамбит Гёринга", "Göring Gambit", "Gēringa gambīts"),
    ("Гамбит Фрома", "From's Gambit", "Froma gambīts"),
    ("Гамбит Эванса", "Evans Gambit", "Evansa gambīts"),
    ("Гамбит Энглунда", "Englund Gambit", "Englunda gambīts"),
    ("Голландская защита", "Dutch Defence", "Holandiešu aizsardzība"),
    ("Голландская защита, ленинградский вариант", "Dutch Defence, Leningrad Variation", "Holandiešu aizsardzība, Ļeņingradas variants"),
    ("Дебют Берда", "Bird's Opening", "Bērda atklātne"),
    ("Дебют Ларсена", "Larsen's Opening", "Larsena atklātne"),
    ("Дебют Понциани", "Ponziani Opening", "Pončāni atklātne"),
    ("Дебют Рети", "Réti Opening", "Rēti atklātne"),
    ("Дебют Сокольского", "Polish Opening", "Sokoļska atklātne"),
    ("Дебют королевской пешки", "King's Pawn Opening", "Karaļa bandinieka atklātne"),
    ("Дебют слона", "Bishop's Opening", "Laidņa atklātne"),
    ("Дебют трёх коней", "Three Knights Game", "Trīs zirdziņu partija"),
    ("Дебют ферзевой пешки", "Queen's Pawn Opening", "Dāmas bandinieka atklātne"),
    ("Дебют четырёх коней", "Four Knights Game", "Četru zirdziņu partija"),
    ("Защита Алехина", "Alekhine's Defence", "Aļehina aizsardzība"),
    ("Защита Бенони", "Benoni Defence", "Benoni aizsardzība"),
    ("Защита Грюнфельда", "Grünfeld Defence", "Grīnfelda aizsardzība"),
    ("Защита Дамиано", "Damiano Defence", "Damiāno aizsardzība"),
    ("Защита Каро — Канн", "Caro–Kann Defence", "Karo–Kanna aizsardzība"),
    ("Защита Каро — Канн, атака Панова", "Caro–Kann Defence, Panov Attack", "Karo–Kanna aizsardzība, Panova uzbrukums"),
    ("Защита Каро — Канн, вариант продвижения", "Caro–Kann Defence, Advance Variation", "Karo–Kanna aizsardzība, virzīšanās variants"),
    ("Защита Каро — Канн, классический вариант", "Caro–Kann Defence, Classical Variation", "Karo–Kanna aizsardzība, klasiskais variants"),
    ("Защита Каро — Канн, разменный вариант", "Caro–Kann Defence, Exchange Variation", "Karo–Kanna aizsardzība, maiņas variants"),
    ("Защита Нимцовича (1…Кc6)", "Nimzowitsch Defence", "Nimcoviča aizsardzība (1…Zc6)"),
    ("Защита Нимцовича", "Nimzo-Indian Defence", "Nimcoviča aizsardzība"),
    ("Защита Оуэна", "Owen's Defence", "Ouena aizsardzība"),
    ("Защита Пирца — Уфимцева", "Pirc Defence", "Pirca–Ufimceva aizsardzība"),
    ("Защита Тарраша", "Tarrasch Defence", "Tarraša aizsardzība"),
    ("Защита Филидора", "Philidor Defence", "Filidora aizsardzība"),
    ("Защита Чигорина", "Chigorin Defence", "Čigorina aizsardzība"),
    ("Защита двух коней", "Two Knights Defence", "Divu zirdziņu aizsardzība"),
    ("Защита двух коней, вариант с Кg5", "Two Knights Defence, Knight Attack", "Divu zirdziņu aizsardzība, variants ar Zg5"),
    ("Индийская защита", "Indian Defence", "Indiešu aizsardzība"),
    ("Испанская партия", "Ruy Lopez", "Spāņu partija"),
    ("Испанская партия, берлинская защита", "Ruy Lopez, Berlin Defence", "Spāņu partija, Berlīnes aizsardzība"),
    ("Испанская партия, гамбит Шлимана", "Ruy Lopez, Schliemann Gambit", "Spāņu partija, Šlīmaņa gambīts"),
    ("Испанская партия, закрытый вариант", "Ruy Lopez, Closed", "Spāņu partija, slēgtais variants"),
    ("Испанская партия, открытый вариант", "Ruy Lopez, Open", "Spāņu partija, atklātais variants"),
    ("Испанская партия, разменный вариант", "Ruy Lopez, Exchange Variation", "Spāņu partija, maiņas variants"),
    ("Итальянская партия", "Italian Game", "Itāļu partija"),
    ("Итальянская партия, Джуоко пианиссимо", "Italian Game, Giuoco Pianissimo", "Itāļu partija, Džuoko pjanissimo"),
    ("Итальянская партия, Джуоко пиано", "Italian Game, Giuoco Piano", "Itāļu partija, Džuoko pjano"),
    ("Каталонское начало", "Catalan Opening", "Katalāņu atklātne"),
    ("Контргамбит Альбина", "Albin Countergambit", "Albina pretgambīts"),
    ("Контргамбит Фалькбеера", "Falkbeer Countergambit", "Falkbēra pretgambīts"),
    ("Королевский гамбит", "King's Gambit", "Karaļa gambīts"),
    ("Королевский гамбит, отказанный", "King's Gambit Declined", "Karaļa gambīts, nepieņemtais"),
    ("Королевский гамбит, принятый", "King's Gambit Accepted", "Karaļa gambīts, pieņemtais"),
    ("Латышский гамбит", "Latvian Gambit", "Latviešu gambīts"),
    ("Лондонская система", "London System", "Londonas sistēma"),
    ("Новоиндийская защита", "Queen's Indian Defence", "Dāmas indiešu aizsardzība"),
    ("Открытая игра", "Open Game", "Atklātā spēle"),
    ("Полуславянская защита", "Semi-Slav Defence", "Pusslāvu aizsardzība"),
    ("Русская партия", "Petrov's Defence", "Krievu partija"),
    ("Северный гамбит", "Danish Gambit", "Ziemeļu gambīts"),
    ("Сицилианская защита", "Sicilian Defence", "Sicīliešu aizsardzība"),
    ("Сицилианская защита, атака Гран-при", "Sicilian Defence, Grand Prix Attack", "Sicīliešu aizsardzība, Grand Prix uzbrukums"),
    ("Сицилианская защита, вариант Алапина", "Sicilian Defence, Alapin Variation", "Sicīliešu aizsardzība, Alapina variants"),
    ("Сицилианская защита, вариант Найдорфа", "Sicilian Defence, Najdorf Variation", "Sicīliešu aizsardzība, Naidorfa variants"),
    ("Сицилианская защита, вариант Паульсена", "Sicilian Defence, Paulsen Variation", "Sicīliešu aizsardzība, Paulsena variants"),
    ("Сицилианская защита, вариант Россолимо", "Sicilian Defence, Rossolimo Variation", "Sicīliešu aizsardzība, Rosolimo variants"),
    ("Сицилианская защита, вариант Свешникова", "Sicilian Defence, Sveshnikov Variation", "Sicīliešu aizsardzība, Svešņikova variants"),
    ("Сицилианская защита, вариант Тайманова", "Sicilian Defence, Taimanov Variation", "Sicīliešu aizsardzība, Taimanova variants"),
    ("Сицилианская защита, вариант дракона", "Sicilian Defence, Dragon Variation", "Sicīliešu aizsardzība, pūķa variants"),
    ("Сицилианская защита, гамбит Смит-Морра", "Sicilian Defence, Smith–Morra Gambit", "Sicīliešu aizsardzība, Smita–Morras gambīts"),
    ("Сицилианская защита, закрытый вариант", "Sicilian Defence, Closed", "Sicīliešu aizsardzība, slēgtais variants"),
    ("Сицилианская защита, классический вариант", "Sicilian Defence, Classical Variation", "Sicīliešu aizsardzība, klasiskais variants"),
    ("Сицилианская защита, московский вариант", "Sicilian Defence, Moscow Variation", "Sicīliešu aizsardzība, Maskavas variants"),
    ("Сицилианская защита, схевенингенский вариант", "Sicilian Defence, Scheveningen Variation", "Sicīliešu aizsardzība, Ševeningenas variants"),
    ("Скандинавская защита", "Scandinavian Defence", "Skandināvu aizsardzība"),
    ("Славянская защита", "Slav Defence", "Slāvu aizsardzība"),
    ("Современная защита", "Modern Defence", "Modernā aizsardzība"),
    ("Староиндийская защита", "King's Indian Defence", "Karaļa indiešu aizsardzība"),
    ("Ферзевый гамбит", "Queen's Gambit", "Dāmas gambīts"),
    ("Ферзевый гамбит, отказанный", "Queen's Gambit Declined", "Dāmas gambīts, nepieņemtais"),
    ("Ферзевый гамбит, принятый", "Queen's Gambit Accepted", "Dāmas gambīts, pieņemtais"),
    ("Французская защита", "French Defence", "Franču aizsardzība"),
    ("Французская защита, вариант Винавера", "French Defence, Winawer Variation", "Franču aizsardzība, Vinavera variants"),
    ("Французская защита, вариант Рубинштейна", "French Defence, Rubinstein Variation", "Franču aizsardzība, Rubinšteina variants"),
    ("Французская защита, вариант Тарраша", "French Defence, Tarrasch Variation", "Franču aizsardzība, Tarraša variants"),
    ("Французская защита, вариант продвижения", "French Defence, Advance Variation", "Franču aizsardzība, virzīšanās variants"),
    ("Французская защита, классический вариант", "French Defence, Classical Variation", "Franču aizsardzība, klasiskais variants"),
    ("Французская защита, разменный вариант", "French Defence, Exchange Variation", "Franču aizsardzība, maiņas variants"),
    ("Центральный дебют", "Center Game", "Centra atklātne"),
    ("Шотландская партия", "Scotch Game", "Skotu partija"),
    ("Шотландский гамбит", "Scotch Gambit", "Skotu gambīts"),
];

/// Название дебюта на трёх языках: (ru, en, lv). Если перевода нет — русское.
pub fn names(moves: &[String]) -> Option<[&'static str; 3]> {
    let ru = name(moves)?;
    Some(
        TRANSLATIONS
            .iter()
            .find(|(r, _, _)| *r == ru)
            .map(|(r, en, lv)| [*r, *en, *lv])
            .unwrap_or([ru, ru, ru]),
    )
}

#[cfg(test)]
pub fn untranslated() -> Vec<&'static str> {
    OPENINGS
        .iter()
        .map(|(_, n)| *n)
        .filter(|n| !TRANSLATIONS.iter().any(|(r, _, _)| r == n))
        .collect()
}
