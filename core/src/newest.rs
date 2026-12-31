//! The newest videos first. YouTube sends the subscriptions in an order of its own, with
//! what it finds "most relevant" on top, and has no way to ask for another one. How old a
//! video is only stands there in words, in the language of the phone.

use crate::feed::{Feed, Item, Kind, flat};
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
    let new = part.blocks.into_iter().flat_map(|b| b.items);
    // They don't say how old they are, and get a row of their own anyway.
    let (mut shorts, new): (Vec<_>, Vec<_>) = new.partition(|i| i.kind == Kind::Short);
    let ages = read(&new);
    let known: Vec<u64> = ages.iter().rev().copied().flatten().take(5).collect();
    let end = match part.more {
        // The list goes on about where this part ends. The one in the middle of the last few
        // counts: some of them can be old ones that don't belong there.
        Some(_) => middle(known).unwrap_or(0),
        None => u64::MAX,
    };
    let mut all = aged(read(&held), held);
    for (age, item) in aged(ages, new) {
        if !all
            .iter()
            .any(|(_, i)| i.kind == item.kind && i.id == item.id)
        {
            all.push((age, item));
        }
    }
    // Those of the same age stay the way YouTube had them.
    all.sort_by_key(|(age, _)| *age);
    let held = all.split_off(all.partition_point(|(age, _)| *age <= end));
    let items = |all: Vec<(u64, Item)>| all.into_iter().map(|(_, item)| item);
    shorts.extend(items(all));
    Newest {
        feed: flat(Feed::of(shorts, part.more)),
        held: items(held).collect(),
    }
}

fn middle(mut ages: Vec<u64>) -> Option<u64> {
    ages.sort_unstable();
    ages.get(ages.len() / 2).copied()
}

/// How old each one is. In a language that can't be read well enough nobody is, and then the
/// order is YouTube's: half of it sorted would be worse than nothing.
fn read(items: &[Item]) -> Vec<Option<u64>> {
    let ages: Vec<_> = items
        .iter()
        .map(|i| i.age.as_deref().filter(|_| !i.live).map(age))
        .collect();
    let read = ages
        .iter()
        .filter(|a| matches!(a, Some(Age::Minutes(_))))
        .count();
    let not = ages
        .iter()
        .filter(|a| matches!(a, Some(Age::Unreadable)))
        .count();
    ages.into_iter()
        .map(|age| match age {
            Some(Age::Minutes(age)) if not * 3 <= read => Some(age),
            _ => None,
        })
        .collect()
}

/// What doesn't say how old it is is as old as the one before it.
fn aged(ages: Vec<Option<u64>>, items: Vec<Item>) -> Vec<(u64, Item)> {
    let mut last = ages.iter().copied().flatten().next().unwrap_or(0);
    let pairs = ages.into_iter().zip(items);
    pairs
        .map(|(age, item)| {
            last = age.unwrap_or(last);
            // Live comes first, and says nothing about the next one.
            (if item.live { 0 } else { last }, item)
        })
        .collect()
}

const MINUTE: u64 = 1;
const HOUR: u64 = 60;
const DAY: u64 = 24 * HOUR;
const WEEK: u64 = 7 * DAY;
const MONTH: u64 = 30 * DAY;
const YEAR: u64 = 365 * DAY;

/// Languages that put no spaces between words. What stands right behind the number counts, so
/// "時間" has to come before "日".
const INSIDE: [(u64, &[&str]); 7] = [
    (0, &["秒", "초", "วินาที"]),
    (MINUTE, &["分", "분", "นาที"]),
    (HOUR, &["時間", "小时", "小時", "시간", "ชั่วโมง"]),
    (
        MONTH,
        &[
            "か月",
            "ヶ月",
            "ヵ月",
            "ケ月",
            "カ月",
            "ヵ月",
            "个月",
            "個月",
            "개월",
            "เดือน",
        ],
    ),
    (
        WEEK,
        &["週", "周", "星期", "个星期", "個星期", "주", "สัปดาห์"],
    ),
    (YEAR, &["年", "년", "ปี"]),
    (DAY, &["日", "天", "일", "วัน"]),
];

/// How words begin, or with "=" all of them. The more exact ones stand further up: "minggu" is
/// a week in Indonesian, and "мин" a minute in Russian.
const STARTS: [(u64, &[&str]); 14] = [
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
            "секунд",
            "ثاني",
            "ثوان",
            "ثان",
            "सेकंड",
            "सेकेंड",
            "másodperc",
            "δευτ",
            "שניי",
            "שניות",
            "সেকেন্ড",
        ],
    ),
    (
        WEEK,
        &[
            "minggu",
            "week",
            "wek",
            "woche",
            "semaine",
            "semana",
            "setman",
            "settiman",
            "tydz",
            "tyg",
            "týd",
            "týž",
            "недел",
            "нед",
            "тиж",
            "седмиц",
            "hafta",
            "tuần",
            "أسبوع",
            "أسابيع",
            "اسبوع",
            "हफ़्त",
            "हफ्त",
            "सप्ताह",
            "veck",
            "uge",
            "uke",
            "viik",
            "săptăm",
            "tjed",
            "nedelj",
            "nedjelj",
            "teden",
            "tedn",
            "hét",
            "hete",
            "εβδομ",
            "שבוע",
            "שבועות",
            "هفته",
            "ہفت",
            "সপ্তাহ",
            "linggo",
            "javë",
            "nädal",
        ],
    ),
    (
        HOUR,
        &[
            "hour",
            "heure",
            "hora",
            "hore",
            "stunde",
            "std",
            "uur",
            "uren",
            "godz",
            "час",
            "саат",
            "сат",
            "saat",
            "jam",
            "giờ",
            "ساع",
            "घंट",
            "घण्ट",
            "tim",
            "tunti",
            "tuntia",
            "hod",
            "sat",
            "ór",
            "ώρ",
            "ωρ",
            "שעה",
            "שעות",
            "שעתיים",
            "گھنٹ",
            "ঘণ্ট",
            "ঘন্ট",
            "oras",
            "orë",
            "tund",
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
            "měs",
            "mjes",
            "maand",
            "miesi",
            "mies",
            "månad",
            "måned",
            "mesec",
            "mesiac",
            "месяц",
            "мес",
            "місяц",
            "міс",
            "bulan",
            "tháng",
            "شهر",
            "أشهر",
            "شهور",
            "मही",
            "माह",
            "kuukau",
            "hónap",
            "μήν",
            "μην",
            "חודש",
            "ماه",
            "مہین",
            "মাস",
            "buwan",
            "muaj",
        ],
    ),
    (
        MINUTE,
        &[
            "min",
            "dakika",
            "phút",
            "мин",
            "хв",
            "دقيق",
            "دقائق",
            "دقیق",
            "मिनट",
            "perc",
            "λεπτ",
            "דקה",
            "דקות",
            "منٹ",
            "মিনিট",
            "menit",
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
            "dies",
            "giorn",
            "dag",
            "dzień",
            "dn",
            "dň",
            "dní",
            "den",
            "день",
            "дн",
            "дан",
            "ден",
            "gün",
            "hari",
            "ngày",
            "يوم",
            "أيام",
            "ايام",
            "दिन",
            "døgn",
            "päiv",
            "dan",
            "zile",
            "nap",
            "ημέρ",
            "ημερ",
            "μέρ",
            "יום",
            "ימים",
            "יומיים",
            "روز",
            "দিন",
            "araw",
            "ditë",
            "päev",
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
            "any",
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
            "سال",
            "साल",
            "वर्ष",
            "år",
            "vuosi",
            "vuot",
            "godin",
            "év",
            "χρόν",
            "έτ",
            "שנה",
            "שנים",
            "שנת",
            "বছর",
            "taon",
            "vit",
            "aasta",
        ],
    ),
    (
        HOUR,
        &[
            "=h", "=hr", "=hrs", "=ora", "=oră", "=ore", "=u", "=ч", "=t", "=ur", "=uro", "=ure",
            "=uri", "=urami",
        ],
    ),
    (
        MONTH,
        &[
            "=mo", "=mos", "=lună", "=luni", "=kk", "=ay", "=kuu", "=kuud",
        ],
    ),
    (DAY, &["=d", "=j", "=days", "=zi", "=pv", "=دن"]),
    (
        YEAR,
        &[
            "=y", "=yr", "=yrs", "=an", "=ans", "=ani", "=a", "=г", "=let", "=leti", "=leta",
            "=lety", "=letom", "=letoma",
        ],
    ),
    (WEEK, &["=w", "=wk", "=wks", "=sem", "=v", "=vk"]),
    (MINUTE, &["=m", "=dk", "=м"]),
    (0, &["=s", "=sn"]),
];

#[derive(Debug, PartialEq)]
enum Age {
    Minutes(u64),
    /// A day in a calendar, or nothing about time at all
    Other,
    /// A number, and a word nobody here knows
    Unreadable,
}

/// "Streamed 3 weeks ago", "il y a 2 jours" and "5日前" as minutes.
fn age(words: &str) -> Age {
    let words = words.to_lowercase();
    let digit = |c: char| match c {
        '0'..='9' => Some(c as u64 - '0' as u64),
        '٠'..='٩' => Some(c as u64 - '٠' as u64),
        '۰'..='۹' => Some(c as u64 - '۰' as u64),
        '०'..='९' => Some(c as u64 - '०' as u64),
        '০'..='৯' => Some(c as u64 - '০' as u64),
        _ => None,
    };
    // Hours in Ukrainian ("2 години тому"), and years in the languages that say it like this
    let godina = if ["преди", "пре ", "пред "].iter().any(|w| words.contains(w)) {
        YEAR
    } else {
        HOUR
    };
    let unit = |text: &str| {
        text.split(|c: char| !c.is_alphabetic() && !is_mark(c))
            .filter(|word| !word.is_empty())
            .find_map(|word| {
                if word.starts_with("годин") {
                    Some(godina)
                } else {
                    unit_of(word)
                }
            })
    };
    let Some(start) = words.find(|c| digit(c).is_some()) else {
        // Arabic and Hebrew have words of their own for one and for two of them.
        let two = words
            .split_whitespace()
            .any(|w| w.ends_with("ين") || w.ends_with("יים"));
        return unit(&words).map_or(Age::Other, |u| Age::Minutes(if two { 2 * u } else { u }));
    };
    let mut number = 0;
    let mut rest = &words[start..];
    while let Some((c, value)) = rest.chars().next().and_then(|c| Some((c, digit(c)?))) {
        number = (number * 10 + value).min(1_000_000);
        rest = &rest[c.len_utf8()..];
    }
    // "12/31/26", "2026. 12. 31." and "12月31日" are days in a calendar.
    let after = rest.trim_start_matches(['/', '.', ':', '-']);
    let is_date =
        after.len() < rest.len() && after.trim_start().starts_with(|c| digit(c).is_some());
    let rest = rest.trim_start();
    if is_date || rest.starts_with('月') || rest.starts_with('월') {
        return Age::Other;
    }
    let inside = INSIDE
        .iter()
        .find(|(_, names)| names.iter().any(|n| rest.starts_with(n)))
        .map(|(unit, _)| *unit);
    match inside.or_else(|| unit(rest)) {
        // "2026年"
        Some(YEAR) if number > 100 => Age::Other,
        Some(unit) => Age::Minutes(number * unit),
        None => Age::Unreadable,
    }
}

/// Signs above and below letters, which Hindi and Arabic write one by one.
fn is_mark(c: char) -> bool {
    matches!(c, '\u{0900}'..='\u{0DFF}' | '\u{0E00}'..='\u{0E7F}' | '\u{064B}'..='\u{065F}' | '\u{0300}'..='\u{036F}')
}

fn unit_of(word: &str) -> Option<u64> {
    STARTS
        .iter()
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
            ("스트리밍 시간: 2일 전", 2 * DAY),
            ("1ヵ月前", MONTH),
            ("3 ч. назад", 3 * HOUR),
            ("2 години тому", 2 * HOUR),
            ("преди 2 години", 2 * YEAR),
            ("преди 3 часа", 3 * HOUR),
            ("преди 4 дни", 4 * DAY),
            ("пре 2 године", 2 * YEAR),
            ("пре 5 сати", 5 * HOUR),
            ("för 3 timmar sedan", 3 * HOUR),
            ("för 2 veckor sedan", 2 * WEEK),
            ("för 1 månad sedan", MONTH),
            ("för 4 år sedan", 4 * YEAR),
            ("for 5 timer siden", 5 * HOUR),
            ("for 2 uger siden", 2 * WEEK),
            ("for 3 uker siden", 3 * WEEK),
            ("for 6 måneder siden", 6 * MONTH),
            ("3 tuntia sitten", 3 * HOUR),
            ("2 päivää sitten", 2 * DAY),
            ("5 kuukautta sitten", 5 * MONTH),
            ("2 vuotta sitten", 2 * YEAR),
            ("před 3 hodinami", 3 * HOUR),
            ("před 2 dny", 2 * DAY),
            ("před 2 týdny", 2 * WEEK),
            ("před 5 měsíci", 5 * MONTH),
            ("před 6 lety", 6 * YEAR),
            ("pred 3 rokmi", 3 * YEAR),
            ("acum 3 ore", 3 * HOUR),
            ("acum 2 zile", 2 * DAY),
            ("acum 2 săptămâni", 2 * WEEK),
            ("acum 5 luni", 5 * MONTH),
            ("acum 1 an", YEAR),
            ("prije 3 sata", 3 * HOUR),
            ("prije 2 dana", 2 * DAY),
            ("prije 3 tjedna", 3 * WEEK),
            ("prije 2 godine", 2 * YEAR),
            ("3 órája", 3 * HOUR),
            ("2 napja", 2 * DAY),
            ("2 hete", 2 * WEEK),
            ("5 hónapja", 5 * MONTH),
            ("4 éve", 4 * YEAR),
            ("30 másodperce", 0),
            ("πριν από 3 ώρες", 3 * HOUR),
            ("πριν από 2 ημέρες", 2 * DAY),
            ("πριν από 5 μήνες", 5 * MONTH),
            ("πριν από 2 χρόνια", 2 * YEAR),
            ("3 ชั่วโมงที่ผ่านมา", 3 * HOUR),
            ("5 นาทีที่ผ่านมา", 5),
            ("2 วันที่ผ่านมา", 2 * DAY),
            ("1 ปีที่แล้ว", YEAR),
            ("לפני 3 שעות", 3 * HOUR),
            ("לפני שעתיים", 2 * HOUR),
            ("לפני 5 ימים", 5 * DAY),
            ("לפני 4 שנים", 4 * YEAR),
            ("۳ ساعت پیش", 3 * HOUR),
            ("۲ روز پیش", 2 * DAY),
            ("۵ سال پیش", 5 * YEAR),
            ("৩ ঘণ্টা আগে", 3 * HOUR),
            ("২ দিন আগে", 2 * DAY),
            ("3 oras ang nakalipas", 3 * HOUR),
            ("2 araw ang nakalipas", 2 * DAY),
            ("fa 2 setmanes", 2 * WEEK),
        ] {
            assert_eq!(super::age(words), Age::Minutes(age), "{words}");
        }
        for words in [
            "",
            "Premieres 12/31/26, 3:00 PM",
            "No views",
            "首播时间：2026年12月31日",
            "12月31日 15:00に公開予定",
            "2026. 12. 31. 오후 3:00에 최초 공개",
        ] {
            assert_eq!(super::age(words), Age::Other, "{words}");
        }
        for words in ["23K views", "3 qwerty"] {
            assert_eq!(super::age(words), Age::Unreadable, "{words}");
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
        assert_eq!(ids(&one.feed), ["live", "a", "b", "c"]);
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
        assert_eq!(ids(&two.feed), ["d", "e", "f", "relevant"]);
        // A part without anything to read lets nobody go.
        let empty = newest(two.held, part(&[], Some("still")));
        assert_eq!(empty.feed.blocks.len(), 0);
        assert_eq!(empty.held.len(), 2);
        let last = part(&[("h", "3 months ago"), ("i", "1 week ago")], None);
        let three = newest(empty.held, last);
        assert_eq!(ids(&three.feed), ["g", "i", "old", "h"]);
        assert!(three.held.is_empty());
    }

    #[test]
    fn an_old_one_near_the_end_waits_too() {
        let items = [
            ("a", "1 hour ago"),
            ("b", "5 hours ago"),
            ("old", "2 months ago"),
            ("c", "6 hours ago"),
        ];
        let one = newest(Vec::new(), part(&items, Some("more")));
        assert_eq!(ids(&one.feed), ["a", "b", "c"]);
        assert_eq!(one.held.len(), 1);
    }

    #[test]
    fn shorts_never_wait() {
        let items = [
            ("old", "3 weeks ago"),
            ("s", "short"),
            ("a", "1 hour ago"),
            ("b", "2 hours ago"),
            ("c", "3 hours ago"),
        ];
        let one = newest(Vec::new(), part(&items, Some("more")));
        let shelf = one.feed.blocks.iter().find(|b| b.title.is_some()).unwrap();
        assert_eq!(shelf.items.len(), 1);
        assert_eq!(one.held.len(), 1);
    }

    #[test]
    fn what_has_no_age_stays_beside_the_one_before_it() {
        let all = part(
            &[("a", "2 days ago"), ("x", "soon"), ("b", "1 day ago")],
            None,
        );
        assert_eq!(ids(&newest(Vec::new(), all).feed), ["b", "a", "x"]);
        // Too much of it can't be read: the order is YouTube's.
        let some = [
            ("a", "3 qwerty"),
            ("b", "2 days ago"),
            ("c", "9 qwerty"),
            ("d", "1 hour ago"),
        ];
        let all = newest(Vec::new(), part(&some, Some("more")));
        assert_eq!(ids(&all.feed), ["a", "b", "c", "d"]);
        // But one date doesn't spoil it.
        let some = [
            ("a", "2 days ago"),
            ("p", "Premieres Dec 31, 3:00 PM"),
            ("b", "1 day ago"),
            ("c", "3 days ago"),
        ];
        assert_eq!(
            ids(&newest(Vec::new(), part(&some, None)).feed),
            ["b", "a", "p", "c"]
        );
        assert_eq!(newest(Vec::new(), part(&[], None)).feed.blocks.len(), 0);
    }
}
