# What the phone stores

Everything is on the phone, in `Application Support/Revisal/`:

- `store.json` — one `StoreFile` (`ios/Revisal/Model/Store.swift`):
  - `books`: each curriculum book (`id` = first 8 bytes of the PDF's SHA-256, `name`, `subject`, `grade` (the student's class), `pages`, `units`).
    A unit has its pages, the `skills` the AI listed for it, `asked` (skill -> questions written) and `stems`
    (normalised stems already asked, at most 400) so new reviews aim at the least-asked skills and never repeat.
  - `sets`: the reviews (at most 200): title, `source` (track, book and unit or bank section, count), questions,
    the student's `choices`, `finishedAt`.
  - `bankSeen`: per bank, the question ids seen in the current round.
  - `explanations`: `<question id>|<the chosen option's text>` (the right option's when it was chosen or nothing was) -> the explanation the student asked for with «اشرح لي», so it stays with its option when «أعد أخطائي» reorders them. Entries from before 1.2 have the question id alone and are still shown. For bank and المنهج questions alike (written once by the student's own provider, Gemini when the question has a figure, an المنهج question with its unit's pages as the reference).
  - a review `source` may carry `weak` (true: «راجع مهاراتي الضعيفة»).
  - each review set may carry `unitId`: the المنهج unit it was written from, and `note`: the pages that could not be read.
  - `settings`: `explainEach` (the explanation right after each answer).
- `books/<id>.pdf` — the added books.
- `texts/<unitId>.pages.txt` — a unit's text with every page checked, read once, so later reviews cost one call.
- `texts/<bookId>-p<page>.txt` — a page without text of its own, transcribed by Gemini once for every unit that has it.
- `texts/<unitId>.txt` — a text that misses pages (from before 1.3, or Gemini was not available): it serves «اشرح لي» only.
- `store-damaged-<time>.json` — a `store.json` that could not be read whole, kept as it was; the student is told.

A book is copied, hashed and read from the disk piece by piece, so its size (300 MB and more) never has to fit in memory.

«مهاراتي» stores nothing: it is counted from `sets` each time (`SkillStats`), finished reviews only, without «أعد أخطائي».

Decoders are lenient: a missing key takes its default. The backup (`Backup.swift`) zips the whole folder, piece by piece; a restore needs a `store.json` with `books`, is written beside the data and checked, and replaces it only when it is whole. AI keys are in the Keychain (service `io.github.ibnkabed.revisal`), never in the backup.
