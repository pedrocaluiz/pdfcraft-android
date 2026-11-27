//! Tokenization for the OptimaMT English-to-Portuguese Marian model.
//! https://huggingface.co/OptimaMT/en-pt documents the target language tag.

use std::collections::HashMap;

use sentencepiece_rs::{SPACE_SYMBOL, SentencePieceProcessor};
use serde_json::Value;

const BRAZILIAN_PORTUGUESE: &str = ">>pt_br<<";
// Leave room for the Portuguese output to expand within the model's position limit.
const MAX_SOURCE_TOKENS: usize = 192;

pub(super) struct Tokenizer {
    source: SentencePieceProcessor,
    target: SentencePieceProcessor,
    vocab: HashMap<String, i32>,
    pieces_by_id: Vec<String>,
    language: i32,
    unknown: i32,
    decoder_start: i32,
    eos: i32,
    max_source_pieces: usize,
}

impl Tokenizer {
    pub(super) fn load(source: &[u8], target: &[u8], vocab: &str, config: &str) -> Result<Self, String> {
        let vocab: HashMap<String, i32> = serde_json::from_str(vocab).map_err(|error| format!("Invalid translation vocabulary. {error}"))?;
        let config: Value = serde_json::from_str(config).map_err(|error| format!("Invalid translation model configuration. {error}"))?;
        // Marian IDs come from the shared vocabulary, separate from each SentencePiece table.
        let mut pieces_by_id = vec![String::new(); vocab.len()];
        for (piece, &id) in &vocab {
            let slot = usize::try_from(id)
                .ok()
                .and_then(|index| pieces_by_id.get_mut(index))
                .filter(|slot| slot.is_empty() && !piece.is_empty())
                .ok_or("Invalid ID or empty piece in the translation vocabulary.")?;
            slot.clone_from(piece);
        }
        let vocab_id = |piece: &str| vocab.get(piece).copied().ok_or_else(|| format!("The translation vocabulary is missing {piece}."));
        let config_id = |field: &str, piece: &str| {
            let id = vocab_id(piece)?;
            if config[field].as_i64() != Some(i64::from(id)) {
                return Err(format!("The translation model configuration and vocabulary disagree on {field}."));
            }
            Ok(id)
        };
        let decoder_start = config_id("decoder_start_token_id", "<pad>")?;
        let eos = config_id("eos_token_id", "</s>")?;
        let max_positions = config["max_position_embeddings"]
            .as_u64()
            .and_then(|value| usize::try_from(value).ok())
            .filter(|&value| value > 2)
            .ok_or("Invalid translation model position limit.")?;

        Ok(Self {
            source: SentencePieceProcessor::from_serialized_model(source)
                .map_err(|error| format!("Invalid source translation tokenizer. {error}"))?,
            target: SentencePieceProcessor::from_serialized_model(target)
                .map_err(|error| format!("Invalid target translation tokenizer. {error}"))?,
            language: vocab_id(BRAZILIAN_PORTUGUESE)?,
            unknown: vocab_id("<unk>")?,
            vocab,
            pieces_by_id,
            decoder_start,
            eos,
            max_source_pieces: max_positions.min(MAX_SOURCE_TOKENS) - 2,
        })
    }

    pub(super) fn encode(&self, text: &str) -> Result<Vec<Vec<i32>>, String> {
        let pieces = self.source.encode(text).map_err(|error| format!("Could not tokenize the selected text. {error}"))?;
        if pieces.is_empty() {
            return Err("Select text to translate.".into());
        }

        let mut chunks = Vec::new();
        let mut remaining = pieces.as_slice();
        while !remaining.is_empty() {
            let take = if remaining.len() <= self.max_source_pieces { remaining.len() } else { chunk_boundary(remaining, self.max_source_pieces) };
            let (chunk, rest) = remaining.split_at(take);
            let mut ids = Vec::with_capacity(take + 2);
            ids.push(self.language);
            ids.extend(chunk.iter().map(|piece| self.vocab.get(piece).copied().unwrap_or(self.unknown)));
            ids.push(self.eos);
            chunks.push(ids);
            remaining = rest;
        }

        Ok(chunks)
    }

    pub(super) fn decode(&self, ids: &[i32]) -> Result<String, String> {
        let pieces = ids
            .iter()
            .copied()
            .take_while(|&id| id != self.eos)
            .filter(|&id| id != self.decoder_start && id != self.language)
            .map(|id| {
                usize::try_from(id)
                    .ok()
                    .and_then(|index| self.pieces_by_id.get(index))
                    .ok_or_else(|| format!("The translation model returned an invalid token ID {id}."))
            })
            .collect::<Result<Vec<_>, _>>()?;
        let text = self.target.decode(&pieces).map_err(|error| format!("Could not read the translated text. {error}"))?;
        if text.trim().is_empty() {
            return Err("The translation model returned no text.".into());
        }
        Ok(text)
    }

    pub(super) fn decoder_start(&self) -> i32 {
        self.decoder_start
    }

    pub(super) fn eos(&self) -> i32 {
        self.eos
    }
}

fn chunk_boundary(pieces: &[String], limit: usize) -> usize {
    let word_start = |&index: &usize| pieces[index].starts_with(SPACE_SYMBOL);
    // Prefer a punctuation boundary in the latter half, then keep a word together if possible.
    ((limit / 2).max(1)..=limit)
        .rfind(|index| word_start(index) && pieces[index - 1].ends_with(['.', '!', '?']))
        .or_else(|| (1..=limit).rfind(word_start))
        .unwrap_or(limit)
}
