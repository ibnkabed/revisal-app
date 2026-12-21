# What the phone stores

Everything is on the phone, in `Application Support/Revisal/`:

- `store.json` — one `StoreFile` (`ios/Revisal/Model/Store.swift`):
  - `books`: each curriculum book (`id` = first 8 bytes of the PDF's SHA-256, `name`, `subject`, `pages`, `units`).
    A unit has its pages, the `skills` the AI listed for it, `asked` (skill -> questions written) and `stems`
    (normalised stems already asked, at most 400) so new reviews aim at the least-asked skills and never repeat.
  - `sets`: the reviews (at most 200): title, `source` (track, book and unit or bank section, count), questions,
    the student's `choices`, `finishedAt`.
  - `bankSeen`: per bank, the question ids seen in the current round.
  - `explanations`: `<question id>|<the chosen option's text>` (the right option's when it was chosen or nothing was) -> the explanation the student asked for with «اشرح لي», so it stays with its option when «أعد أخطائي» reorders them. Entries from before 1.2 have the question id alone and are still shown. For bank and المنهج questions alike (written once by the student's own provider, Gemini when the question has a figure, an المنهج question with its unit's pages as the reference).
  - a review `source` may carry `weak` (true: «راجع مهاراتي الضعيفة»).
  - each review set may carry `unitId`: the المنهج unit it was written from.
  - `settings`: `explainEach` (the explanation right after each answer).
- `books/<id>.pdf` — the added books.
- `texts/<unitId>.txt` — a unit's text, read once (Gemini transcribes scanned pages), so later reviews cost one call.

«مهاراتي» stores nothing: it is counted from `sets` each time (`SkillStats`), finished reviews only, without «أعد أخطائي».

Decoders are lenient: a missing key takes its default. The backup (`Backup.swift`) zips the whole folder; a restore needs a `store.json` with `books`. AI keys are in the Keychain (service `io.github.ibnkabed.revisal`), never in the backup.
