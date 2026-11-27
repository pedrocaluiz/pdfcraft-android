//! Look up definitions in the app's bundled Kaikki extracts.

use unicode_normalization::UnicodeNormalization;

const LICENSE_URL: &str = "https://creativecommons.org/licenses/by-sa/4.0/";

struct Dictionary {
    language: &'static str,
    edition: &'static str,
    article_url: &'static str,
    catalogue: &'static str,
}

const DICTIONARIES: [Dictionary; 2] = [
    Dictionary {
        language: "English",
        edition: "Simple English Wiktionary",
        article_url: "https://simple.wiktionary.org/wiki/",
        catalogue: include_str!("../dictionary/en.tsv"),
    },
    Dictionary {
        language: "Português",
        edition: "Wikcionário em português",
        article_url: "https://pt.wiktionary.org/wiki/",
        catalogue: include_str!("../dictionary/pt.tsv"),
    },
];

pub(super) struct Definition {
    pub(super) glosses: Vec<String>,
    pub(super) source: String,
}

pub(super) fn define(query: &str) -> Option<Definition> {
    let query: String = query.trim().nfc().collect();
    let bare = query.trim_matches(|character: char| !character.is_alphanumeric());
    if bare.is_empty() {
        return None;
    }
    let lowercase: String = query.to_lowercase().nfc().collect();
    let bare_lowercase: String = bare.to_lowercase().nfc().collect();
    let candidates = [query.as_str(), lowercase.as_str(), bare, bare_lowercase.as_str()];

    let matches: Vec<_> = DICTIONARIES
        .iter()
        .filter_map(|dictionary| {
            let entry = candidates.iter().find_map(|key| find_entry(dictionary.catalogue, key))?;
            let (article, glosses) = entry.split_once('\t')?;
            Some((dictionary, article, glosses))
        })
        .collect();
    if matches.is_empty() {
        return None;
    }

    let mut glosses = Vec::new();
    let mut credits = Vec::new();
    for (dictionary, article, meanings) in &matches {
        glosses.extend(meanings.split('\t').map(|gloss| if matches.len() > 1 { format!("{} · {gloss}", dictionary.language) } else { gloss.into() }));
        credits.push(format!("{} · {}{article}", dictionary.edition, dictionary.article_url));
    }
    let source = format!("{}\nAdapted from Kaikki · CC BY-SA 4.0 · {LICENSE_URL}", credits.join("\n"));
    Some(Definition { glosses, source })
}

/// Narrow the byte range to complete rows at each step. Newlines delimit UTF-8
/// rows even when the midpoint falls inside a multibyte character.
fn find_entry<'a>(catalogue: &'a str, key: &str) -> Option<&'a str> {
    let mut start = 0;
    let mut end = catalogue.len();
    while start < end {
        let midpoint = start + (end - start) / 2;
        let row_start = catalogue.as_bytes().get(start..midpoint)?.iter().rposition(|byte| *byte == b'\n').map_or(start, |offset| start + offset + 1);
        let (row, _) = catalogue.get(row_start..end)?.split_once('\n')?;
        let (word, fields) = row.split_once('\t')?;
        match word.cmp(key) {
            std::cmp::Ordering::Less => start = row_start + row.len() + 1,
            std::cmp::Ordering::Greater => end = row_start,
            std::cmp::Ordering::Equal => return Some(fields),
        }
    }
    None
}

#[cfg(test)]
mod tests {
    use super::define;

    #[test]
    fn finds_english_definitions_with_article_attribution() {
        let definition = define("“BOOKSHOP.”").expect("English definition");
        assert!(definition.glosses.iter().any(|gloss| gloss.contains("sells books")));
        assert!(definition.source.contains("https://simple.wiktionary.org/wiki/bookshop"));
    }

    #[test]
    fn accepts_decomposed_portuguese_accents_from_pdf_text() {
        let definition = define("ac\u{0327}a\u{0303}o").expect("Portuguese definition");
        assert!(definition.glosses.iter().any(|gloss| gloss.contains("atuar")));
        assert!(definition.source.contains("https://pt.wiktionary.org/wiki/a%C3%A7%C3%A3o"));
    }

    #[test]
    fn returns_no_definition_for_unlisted_words_and_punctuation() {
        assert!(define("pdfcraftexamplezzpdfzz").is_none());
        assert!(define("\u{2060}…").is_none());
    }
}
