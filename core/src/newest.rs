//! The newest videos first. YouTube sends the subscriptions in an order of its own, with
//! what it finds "most relevant" on top, and has no way to ask for another one. How old a
//! video is only stands there in words, in the language of the phone.

use crate::feed::{Feed, Item, flat};
use serde::Serialize;

#[derive(Debug, PartialEq, Serialize)]
pub struct Newest {
    pub feed: Feed,
    /// Older than what the next part can start with. Send them along with that one.
    pub held: Vec<Item>,
}

/// `held` is what the part before kept back. Nothing that is shown already ever moves, so
/// an old video waits until the list has got that far.
pub fn newest(held: Vec<Item>, part: Feed) -> Newest {
    let new: Vec<Item> = part.blocks.into_iter().flat_map(|b| b.items).collect();
    // The list goes on where this part ends. A single old one there may be out of order.
    let end = new.iter().rev().filter_map(known).take(3).max();
    let end = end.filter(|_| part.more.is_some()).unwrap_or(u64::MAX);
    let mut all = aged(held);
    for (age, item) in aged(new) {
        if !all
            .iter()
            .any(|(_, i)| i.kind == item.kind && i.id == item.id)
        {
            all.push((age, item));
        }
    }
    // Those of the same age stay the way YouTube had them.
    all.sort_by_key(|(age, _)| *age);
    let shown = match all.partition_point(|(age, _)| *age <= end) {
        // An empty part would look like the end.
        0 => all.len(),
        some => some,
    };
    let held = all.split_off(shown);
    let items = |all: Vec<(u64, Item)>| all.into_iter().map(|(_, item)| item).collect();
    Newest {
        feed: flat(Feed::of(items(all), part.more)),
        held: items(held),
    }
}

/// What doesn't say how old it is, like a short, is as old as the one before it.
fn aged(items: Vec<Item>) -> Vec<(u64, Item)> {
    let mut last = items.iter().find_map(known).unwrap_or(0);
    let mut all = Vec::with_capacity(items.len());
    for item in items {
        last = known(&item).unwrap_or(last);
        // Live comes first, and says nothing about the next one.
        all.push((if item.live { 0 } else { last }, item));
    }
    all
}

fn known(item: &Item) -> Option<u64> {
    if item.live {
        return None;
    }
    minutes(item.age.as_deref()?)
}

const MINUTE: u64 = 1;
const HOUR: u64 = 60;
const DAY: u64 = 24 * HOUR;
const WEEK: u64 = 7 * DAY;
const MONTH: u64 = 30 * DAY;
const YEAR: u64 = 365 * DAY;

/// Languages that put no spaces between words. The first one that is in there counts, so
/// "時間" has to come before "日".
const INSIDE: [(u64, &[&str]); 7] = [
    (0, &["秒", "초"]),
    (MINUTE, &["分", "분"]),
    (HOUR, &["時間", "小时", "小時", "시간"]),
    (MONTH, &["か月", "ヶ月", "カ月", "个月", "個月", "개월"]),
    (WEEK, &["週", "周", "星期", "주"]),
    (YEAR, &["年", "년"]),
    (DAY, &["日", "天", "일"]),
];

/// How words begin. The more exact ones stand further up: "minggu" is a week in Indonesian,
/// and "годин" are hours in Ukrainian, while "год" is a year in Russian.
const STARTS: [(u64, &[&str]); 11] = [
    (
        WEEK,
        &[
            "minggu",
            "week",
            "wek",
            "woche",
            "semaine",
            "semana",
            "settiman",
            "tydz",
            "tyg",
            "недел",
            "нед",
            "тиж",
            "hafta",
            "tuần",
            "أسبوع",
            "أسابيع",
            "اسبوع",
            "हफ़्त",
            "हफ्त",
            "सप्ताह",
        ],
    ),
    (
        HOUR,
        &[
            "годин",
            "hour",
            "heure",
            "hora",
            "stunde",
            "std",
            "uur",
            "uren",
            "godz",
            "час",
            "saat",
            "jam",
            "giờ",
            "ساع",
            "घंट",
        ],
    ),
    (
        MONTH,
        &[
            "month",
            "mois",
            "monat",
            "mes",
            "mês",
            "maand",
            "miesi",
            "mies",
            "месяц",
            "мес",
            "міс",
            "bulan",
            "tháng",
            "شهر",
            "أشهر",
            "شهور",
            "मही",
            "माह",
        ],
    ),
    (
        MINUTE,
        &[
            "min",
            "dakika",
            "menit",
            "phút",
            "мин",
            "хв",
            "دقيق",
            "دقائق",
            "मिनट",
        ],
    ),
    (
        0,
        &[
            "sec",
            "sek",
            "seg",
            "saniye",
            "detik",
            "giây",
            "сек",
            "ثاني",
            "ثوان",
            "सेकंड",
            "सेकेंड",
        ],
    ),
    (
        DAY,
        &[
            "day",
            "jour",
            "tag",
            "día",
            "dia",
            "giorn",
            "dag",
            "dzień",
            "dni",
            "день",
            "дн",
            "дня",
            "gün",
            "hari",
            "ngày",
            "يوم",
            "أيام",
            "ايام",
            "दिन",
        ],
    ),
    (
        YEAR,
        &[
            "year",
            "année",
            "anno",
            "anni",
            "año",
            "ano",
            "jahr",
            "jaar",
            "rok",
            "lat",
            "год",
            "лет",
            "рік",
            "рок",
            "yıl",
            "tahun",
            "năm",
            "سن",
            "عام",
            "أعوام",
            "साल",
            "वर्ष",
        ],
    ),
    // Written as "3h", "2 w" or "5 mo", and words too short for the list above
    (HOUR, &["=h", "=hr", "=hrs", "=ora", "=ore", "=u"]),
    (MONTH, &["=mo", "=mos"]),
    (DAY, &["=d", "=j", "=days"]),
    (YEAR, &["=y", "=yr", "=yrs", "=an", "=ans", "=a", "=г"]),
];
const LAST: [(u64, &[&str]); 5] = [
    (WEEK, &["=w", "=wk", "=wks", "=sem"]),
    (DAY, &["=день", "=дні", "=днів"]),
    (MONTH, &["=ay"]),
    (MINUTE, &["=m", "=dk"]),
    (0, &["=s", "=sn"]),
];

/// "Streamed 3 weeks ago", "il y a 2 jours" and "5日前" as minutes.
fn minutes(words: &str) -> Option<u64> {
    let words = words.to_lowercase();
    let digit = |c: char| match c {
        '0'..='9' => Some(c as u64 - '0' as u64),
        '٠'..='٩' => Some(c as u64 - '٠' as u64),
        '۰'..='۹' => Some(c as u64 - '۰' as u64),
        '०'..='९' => Some(c as u64 - '०' as u64),
        _ => None,
    };
    let start = words.find(|c| digit(c).is_some());
    let mut number = 0;
    let mut rest = words.as_str();
    if let Some(start) = start {
        rest = &words[start..];
        while let Some((c, value)) = rest.chars().next().and_then(|c| Some((c, digit(c)?))) {
            number = (number * 10 + value).min(1_000_000);
            rest = &rest[c.len_utf8()..];
        }
        // "12/31/26" is a day in a calendar.
        if rest.starts_with(['/', '.', ':']) && rest[1..].starts_with(|c| digit(c).is_some()) {
            return None;
        }
    } else {
        // Arabic has a word of its own for one and for two of them.
        number = if words.contains("تين") || words.contains("ين ") || words.ends_with("ين") {
            2
        } else {
            1
        };
    }
    let unit = |text: &str| {
        text.split(|c: char| !c.is_alphabetic() && !is_mark(c))
            .filter(|word| !word.is_empty())
            .find_map(unit_of)
    };
    // The unit stands behind the number. Only when it doesn't, all of it counts.
    let unit = INSIDE
        .iter()
        .find(|(_, names)| names.iter().any(|n| rest.contains(n)))
        .map(|(unit, _)| *unit)
        .or_else(|| unit(rest))
        .or_else(|| start.is_none().then(|| unit(&words)).flatten())?;
    Some(number * unit)
}

/// Signs above and below letters, which Hindi and Arabic write one by one.
fn is_mark(c: char) -> bool {
    matches!(c, '\u{0900}'..='\u{097F}' | '\u{064B}'..='\u{065F}' | '\u{0300}'..='\u{036F}')
}

fn unit_of(word: &str) -> Option<u64> {
    STARTS
        .iter()
        .chain(&LAST)
        .find(|(_, names)| {
            names.iter().any(|name| match name.strip_prefix('=') {
                Some(whole) => word == whole,
                None => word.starts_with(name),
            })
        })
        .map(|(unit, _)| *unit)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::feed::Kind;

    #[test]
    fn ages_are_read_in_many_languages() {
        for (words, age) in [
            ("30 seconds ago", 0),
            ("5 minutes ago", 5),
            ("2 hours ago", 2 * HOUR),
            ("Streamed 1 day ago", DAY),
            ("3 weeks ago", 3 * WEEK),
            ("11 months ago", 11 * MONTH),
            ("12 years ago", 12 * YEAR),
            ("3h ago", 3 * HOUR),
            ("2w ago", 2 * WEEK),
            ("5mo ago", 5 * MONTH),
            ("4d ago", 4 * DAY),
            ("7m ago", 7),
            ("1y ago", YEAR),
            ("il y a 2 minutes", 2),
            ("il y a 3 heures", 3 * HOUR),
            ("il y a 1 jour", DAY),
            ("diffusé il y a 2 semaines", 2 * WEEK),
            ("il y a 6 mois", 6 * MONTH),
            ("il y a 1 an", YEAR),
            ("il y a 4 ans", 4 * YEAR),
            ("5分钟前", 5),
            ("3小时前", 3 * HOUR),
            ("2天前", 2 * DAY),
            ("1周前", WEEK),
            ("4个月前", 4 * MONTH),
            ("9年前", 9 * YEAR),
            ("3 小時前", 3 * HOUR),
            ("vor 3 Stunden", 3 * HOUR),
            ("vor 1 Tag", DAY),
            ("vor 2 Wochen", 2 * WEEK),
            ("vor 5 Monaten", 5 * MONTH),
            ("vor 1 Jahr", YEAR),
            ("hace 6 horas", 6 * HOUR),
            ("hace 2 días", 2 * DAY),
            ("hace 1 mes", MONTH),
            ("hace 3 años", 3 * YEAR),
            ("há 2 semanas", 2 * WEEK),
            ("há 8 meses", 8 * MONTH),
            ("há 1 ano", YEAR),
            ("2 ore fa", 2 * HOUR),
            ("1 ora fa", HOUR),
            ("3 giorni fa", 3 * DAY),
            ("2 settimane fa", 2 * WEEK),
            ("1 anno fa", YEAR),
            ("4 uur geleden", 4 * HOUR),
            ("2 dagen geleden", 2 * DAY),
            ("3 maanden geleden", 3 * MONTH),
            ("5 godzin temu", 5 * HOUR),
            ("2 dni temu", 2 * DAY),
            ("1 tydzień temu", WEEK),
            ("3 lata temu", 3 * YEAR),
            ("5 часов назад", 5 * HOUR),
            ("2 дня назад", 2 * DAY),
            ("1 год назад", YEAR),
            ("6 лет назад", 6 * YEAR),
            ("5 годин тому", 5 * HOUR),
            ("3 дні тому", 3 * DAY),
            ("2 роки тому", 2 * YEAR),
            ("3 saat önce", 3 * HOUR),
            ("2 gün önce", 2 * DAY),
            ("4 ay önce", 4 * MONTH),
            ("1 yıl önce", YEAR),
            ("قبل 3 ساعات", 3 * HOUR),
            ("قبل ساعتين", 2 * HOUR),
            ("قبل يوم واحد", DAY),
            ("قبل ٥ أيام", 5 * DAY),
            ("2 घंटे पहले", 2 * HOUR),
            ("3 दिन पहले", 3 * DAY),
            ("4 महीने पहले", 4 * MONTH),
            ("5 jam yang lalu", 5 * HOUR),
            ("2 minggu yang lalu", 2 * WEEK),
            ("3 menit yang lalu", 3),
            ("6 時間前", 6 * HOUR),
            ("2 日前", 2 * DAY),
            ("3 週間前", 3 * WEEK),
            ("1 か月前", MONTH),
            ("7시간 전", 7 * HOUR),
            ("2일 전", 2 * DAY),
            ("5개월 전", 5 * MONTH),
        ] {
            assert_eq!(minutes(words), Some(age), "{words}");
        }
        for words in ["", "Premieres 12/31/26, 3:00 PM", "No views", "23K views"] {
            assert_eq!(minutes(words), None, "{words}");
        }
    }

    fn item(id: &str, age: &str) -> Item {
        Item {
            kind: if age == "short" {
                Kind::Short
            } else {
                Kind::Video
            },
            id: id.into(),
            title: id.into(),
            thumbnail: None,
            channel: None,
            views: None,
            age: (!matches!(age, "short" | "live")).then(|| age.to_owned()),
            length: None,
            live: age == "live",
            watched: None,
        }
    }

    fn part(items: &[(&str, &str)], more: Option<&str>) -> Feed {
        let items = items.iter().map(|(id, age)| item(id, age)).collect();
        Feed::of(items, more.map(str::to_owned))
    }

    fn ids(feed: &Feed) -> Vec<&str> {
        let items = feed.blocks.iter().flat_map(|b| &b.items);
        items.map(|i| i.id.as_str()).collect()
    }

    #[test]
    fn old_videos_wait_until_the_list_gets_there() {
        let first = part(
            &[
                ("relevant", "3 days ago"),
                ("old", "2 months ago"),
                ("b", "2 hours ago"),
                ("live", "live"),
                ("a", "1 hour ago"),
                ("c", "5 hours ago"),
                ("d", "20 hours ago"),
            ],
            Some("next"),
        );
        let one = newest(Vec::new(), first);
        assert_eq!(ids(&one.feed), ["live", "a", "b", "c", "d"]);
        let second = part(
            &[
                ("e", "1 day ago"),
                ("f", "2 days ago"),
                ("relevant", "3 days ago"),
                ("g", "4 days ago"),
            ],
            Some("last"),
        );
        let two = newest(one.held, second);
        assert_eq!(ids(&two.feed), ["e", "f", "relevant", "g"]);
        let three = newest(
            two.held,
            part(&[("h", "3 months ago"), ("i", "1 week ago")], None),
        );
        assert_eq!(ids(&three.feed), ["i", "old", "h"]);
        assert!(three.held.is_empty());
    }

    #[test]
    fn what_has_no_age_stays_beside_the_one_before_it() {
        let all = newest(
            Vec::new(),
            part(
                &[("a", "2 days ago"), ("x", "soon"), ("b", "1 day ago")],
                None,
            ),
        );
        assert_eq!(ids(&all.feed), ["b", "a", "x"]);
        // Nothing can be read: the order is YouTube's.
        let all = newest(
            Vec::new(),
            part(&[("a", "???"), ("b", "!!!")], Some("more")),
        );
        assert_eq!(ids(&all.feed), ["a", "b"]);
        assert_eq!(newest(Vec::new(), part(&[], None)).feed.blocks.len(), 0);
    }
}
