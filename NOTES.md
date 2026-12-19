PDF Pro 1.0.1

Fixes
- Saving after editing a paragraph and adding form fields could fail with "the saved PDF is damaged". Fixed.
- Find blanks now names each new field after the words just before it (for example "Date"), not the whole line.
- Remove hidden data no longer strips the names from form fields.
- Saves to a file opened from another app can never go to an old original that happened to have the same name. Two quick saves no longer overlap, and more apps accept the save.
- Restoring an earlier version now also saves it back to Google Drive or the app it came from.
- ID card scans stay at real size whatever paper size is chosen.
- Phone numbers written with brackets, like (0161) 496 0000, are now found by Find and redact.
- Setting a PIN works on phones with little free memory, and a check that runs short of memory says so instead of closing.

Privacy
- Vault documents no longer leave plain copies outside the vault: no version-history copies, recovery drafts or saved thumbnails, and Save a copy or extracted pages from a vault document stay in the vault.
- The vault always seals when PDF Pro leaves the screen, even with automatic saving off.
- Screenshots are blocked and the recent-apps preview is blank while the vault is open. With an app lock on, the recent-apps preview is blank (Android 13 and later).
- If PDF Pro stops while opening the vault, nothing is duplicated, and the start-up seal no longer slows opening the app.

PDF/A
- Archive copies now pass the veraPDF PDF/A-2b checker, including documents with notes and form fields added in PDF Pro.
- Documents using the standard PDF fonts (Helvetica, Times, Courier) can now be made into PDF/A: matching fonts with the same letter widths are built in, so nothing moves.

Also
- Opening a PDF from another app goes straight to the document, without the opening animation or the welcome.
- Match my wallpaper is offered only on Android 12 and later, where it works.
- Deleting a document also deletes its earlier versions.
