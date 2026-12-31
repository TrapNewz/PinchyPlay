//! "Report a bug" and "Request a feature": what someone wrote, as an address that opens
//! GitHub's page for a new issue with everything filled in. The person sends it there, with
//! their own account. So the app needs no key, and nothing goes out by itself.

use crate::request::escaped;
use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, Copy, PartialEq, Eq, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum Kind {
    Bug,
    Idea,
}

#[derive(Debug, Clone, Deserialize)]
pub struct Report {
    pub kind: Kind,
    /// The Apple TV app has a repository of its own.
    #[serde(default)]
    pub tv: bool,
    #[serde(default)]
    pub title: String,
    #[serde(default)]
    pub what: String,
    /// The version of the app and the phone, as the person left it.
    #[serde(default)]
    pub device: String,
}

#[derive(Debug, PartialEq, Serialize)]
pub struct Page {
    pub address: String,
    /// It was too long for an address, and the end is missing.
    pub is_cut: bool,
}

/// GitHub answers no longer ones. Someone who isn't signed in is sent on with the whole
/// address inside another one, where every `%` takes three letters, so that is what counts.
const LONGEST: usize = 7500;

pub fn page(report: &Report) -> Page {
    let what = report.what.trim();
    let whole = address(report, what);
    if fits(&whole) {
        return Page {
            address: whole,
            is_cut: false,
        };
    }
    // Half as much, a quarter more, and so on, until it is as much as fits.
    let ends: Vec<usize> = what.char_indices().map(|(at, _)| at).collect();
    let (mut fine, mut much) = (0, ends.len());
    while much - fine > 1 {
        let middle = fine.midpoint(much);
        if fits(&address(report, &cut(what, ends[middle]))) {
            fine = middle;
        } else {
            much = middle;
        }
    }
    Page {
        address: address(report, &cut(what, ends.get(fine).copied().unwrap_or(0))),
        is_cut: true,
    }
}

fn cut(what: &str, end: usize) -> String {
    format!("{}…", what[..end].trim_end())
}

fn fits(address: &str) -> bool {
    escaped(address).len() <= LONGEST
}

/// The names of the fields are in `.github/ISSUE_TEMPLATE` of both repositories. The forms
/// also set the label, which an address may only do for people who work on the repository.
fn address(report: &Report, what: &str) -> String {
    let repository = if report.tv {
        "PinchyPlay-TV"
    } else {
        "PinchyPlay"
    };
    let form = match report.kind {
        Kind::Bug => "bug.yml",
        Kind::Idea => "idea.yml",
    };
    let mut address =
        format!("https://github.com/TrapNewz/{repository}/issues/new?template={form}");
    // A title is one line, and nobody reads a long one.
    let title: String = report
        .title
        .split_whitespace()
        .collect::<Vec<_>>()
        .join(" ");
    let title: String = title.chars().take(120).collect();
    let device: String = report.device.trim().chars().take(150).collect();
    for (name, words) in [("title", &*title), ("what", what), ("device", &*device)] {
        if !words.is_empty() {
            address += &format!("&{name}={}", escaped(words));
        }
    }
    address
}

#[cfg(test)]
mod tests {
    use super::*;

    fn bug(what: &str) -> Report {
        Report {
            kind: Kind::Bug,
            tv: false,
            title: " No sound\n& no picture ".into(),
            what: what.into(),
            device: "PinchyPlay 0.4.0, iOS 27.2".into(),
        }
    }

    #[test]
    fn what_someone_wrote_stays_in_its_field() {
        let page = page(&bug("It stops.\n1. Open a video & wait #5?labels=x"));
        assert_eq!(
            page.address,
            "https://github.com/TrapNewz/PinchyPlay/issues/new?template=bug.yml\
             &title=No%20sound%20%26%20no%20picture\
             &what=It%20stops.%0A1.%20Open%20a%20video%20%26%20wait%20%235%3Flabels%3Dx\
             &device=PinchyPlay%200.4.0%2C%20iOS%2027.2"
        );
        assert!(!page.is_cut);
    }

    #[test]
    fn nothing_written_is_a_page_with_nothing_filled_in() {
        let page = page(&serde_json::from_str(r#"{"kind":"idea","tv":true}"#).unwrap());
        assert_eq!(
            page.address,
            "https://github.com/TrapNewz/PinchyPlay-TV/issues/new?template=idea.yml"
        );
    }

    #[test]
    fn a_long_text_is_cut_and_keeps_the_device() {
        for one in ["words and ", "视频", "🦀", "\"%&", "x"] {
            let what = one.repeat(9000 / one.chars().count());
            let page = page(&bug(&what));
            assert!(page.is_cut);
            assert!(escaped(&page.address).len() <= LONGEST);
            // As much as fits, not much less
            assert!(escaped(&page.address).len() > LONGEST - 80, "{one}");
            assert!(page.address.ends_with("iOS%2027.2"));
            assert!(page.address.contains("%E2%80%A6&device="));
        }
    }

    #[test]
    fn a_very_long_title_leaves_room() {
        let mut long = bug("");
        long.title = "🦀".repeat(5000);
        long.device = "🦀".repeat(5000);
        let page = page(&long);
        assert!(escaped(&page.address).len() < LONGEST);
        assert!(!page.is_cut);
    }
}
