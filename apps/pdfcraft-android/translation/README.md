# Offline translation credits

The English-to-Brazilian-Portuguese model comes from the [OptimaMT en-pt distribution](https://huggingface.co/OptimaMT/en-pt/tree/bbbabe8c93a18162e9356ce499a3cd9a701af5fd), licensed under [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/). OptimaMT adapted the [Xenova ONNX export](https://huggingface.co/Xenova/opus-mt-en-ROMANCE/tree/9d2ba69ac80c) of the [Helsinki-NLP OPUS-MT model](https://huggingface.co/Helsinki-NLP/opus-mt-en-ROMANCE). PdfCraft ships the upstream quantized encoder and merge decoder, config, vocab, and tokenizers unmodified. The APK carries the model licence in `assets/translation/` and the credits in `assets/licences/translation/`. The file `assets.lock` pins the sources and checksums.

- [Microsoft ONNX Runtime for Android 1.23.2](https://central.sonatype.com/artifact/com.microsoft.onnxruntime/onnxruntime-android/1.23.2) is licensed under MIT. `ONNX-Runtime-MIT.txt` is from Microsoft’s 1.23.2 PyPI distribution. `ONNX-Runtime-ThirdPartyNotices.txt` is from Microsoft’s 1.23.2 Maven Java package.
- [sentencepiece-rs 0.2.2](https://crates.io/crates/sentencepiece-rs/0.2.2) by Rayato159 is licensed under Apache-2.0.

The APK carries the runtime and tokenizer notices in `assets/licences/translation/`.
