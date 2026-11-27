//! Android bindings for the bundled dictionaries and the on-device model tokenizer.

use std::sync::Arc;

use crate::{dictionary, translation::Tokenizer};

#[derive(Debug, thiserror::Error, uniffi::Error)]
#[uniffi(flat_error)]
pub enum LookupError {
    #[error("The translation vocabulary could not be loaded.")]
    InvalidModel,
    #[error("The selection could not be translated.")]
    InvalidSelection,
}

#[derive(uniffi::Record)]
pub struct DictionaryDefinition {
    pub text: String,
    pub credit: String,
}

#[uniffi::export]
pub fn define_selection(text: String) -> Option<DictionaryDefinition> {
    dictionary::define(&text).map(|definition| DictionaryDefinition { text: definition.glosses.join("\n\n"), credit: definition.source })
}

#[derive(uniffi::Object)]
pub struct LookupTokenizer(Tokenizer);

#[uniffi::export]
impl LookupTokenizer {
    #[uniffi::constructor]
    pub fn new(source: Vec<u8>, target: Vec<u8>, vocab: String, configuration: String) -> Result<Arc<Self>, LookupError> {
        let tokenizer = Tokenizer::load(&source, &target, &vocab, &configuration).map_err(|_| LookupError::InvalidModel)?;
        Ok(Arc::new(Self(tokenizer)))
    }

    pub fn encode(&self, text: String) -> Result<Vec<Vec<i32>>, LookupError> {
        self.0.encode(&text).map_err(|_| LookupError::InvalidSelection)
    }

    pub fn decode(&self, ids: Vec<i32>) -> Result<String, LookupError> {
        self.0.decode(&ids).map_err(|_| LookupError::InvalidSelection)
    }

    pub fn decoder_start(&self) -> i32 {
        self.0.decoder_start()
    }

    pub fn eos(&self) -> i32 {
        self.0.eos()
    }
}
