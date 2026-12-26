# Neki offline word lists

All six derived lists are distributed under [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/).
The lists are lowercased, NFC-normalized, filtered to the supported alphabet and 1–32 letters, deduplicated, prefixed with common greetings and everyday words, and limited to 30,000 entries each.

* uk, de, fr, es — [Hermit Dave, FrequencyWords, OpenSubtitles 2018](https://github.com/hermitdave/FrequencyWords/tree/master/content/2018), respective language_50k.txt files. Counts discarded.
* be — [Universal Dependencies, Belarusian HSE contributors](https://github.com/UniversalDependencies/UD_Belarusian-HSE), surface forms counted from the training, development and test partitions.
* kk — [Universal Dependencies, Kazakh KTB contributors](https://github.com/UniversalDependencies/UD_Kazakh-KTB), surface forms counted from the training and test partitions. Appended previously absent forms from [Hermit Dave, FrequencyWords, OpenSubtitles 2018, kk_full.txt](https://github.com/hermitdave/FrequencyWords/blob/bd9e23103f0a7f89b4c604ecf8638e6f62ee0211/content/2018/kk/kk_full.txt), retaining frequency order and 2–32 letters, discarding counts.
