# Daedalus

A PDF editor for Android. Open a PDF, tap some text and change it. No ads, no accounts, no internet access.

Daedalus is named after the craftsman of Greek myth who built the labyrinth. The icon is delta, the first letter of his name, with a way in to the middle.

> **Test version.** 0.0.1 is only for trying out text changes on real PDFs. Get the APK from [Releases](https://github.com/ItzAeksia/Daedalus/releases).

## What it does now

- Opens PDFs from your phone, or shared from another app, including ones with a password you know
- **Tap text to change it.** Fix a typo, date, name or amount, add words or remove them
- Shows before and after, close up, before you keep anything
- Tells you which font it used: the PDF's own, a free twin with the same letter widths, or the closest match
- Amounts in a column stay lined up on the right
- Undo and redo
- **Never touches your original.** You save a copy
- Zoom with two fingers
- 16 themes, 4 fonts and adjustable text size

## What it can't do yet

- **Scans.** The words are part of a picture, so Daedalus says so instead of pretending
- Right-to-left text
- Move an underline when the text above it gets longer or shorter
- Push text onto the next line. A longer change moves the rest of that line along, and warns you if it runs out of space
- Pictures, comments, forms, signing, merging and splitting. These are planned

PDFs locked against changes by whoever made them stay locked. Changing a digitally signed PDF breaks its signature, so the app warns you first.

If you open a file using its owner's password, the copy you save uses that password for opening too.

## How the editing works

Most free tools rebuild the whole page to change one word, which can shift or damage everything else on it. Daedalus finds the few instructions that draw the letters you changed, and replaces only those. The rest of the page's drawing instructions stay exactly as they were.

It was checked on 30 PDFs with 77 changes. 75 worked. The other 2 were in a file whose hidden text is scrambled. In a wider check of 92 PDFs, 76 single-letter changes worked and none disturbed the rest of the page. The others were scans, locked files, or text Daedalus couldn't find or read.

## Privacy

Daedalus has no permission to use the internet. It keeps a working copy of the open PDF in its own private storage, and deletes it when you close the file. If the app is closed suddenly, the copy is deleted next time you open it.

## Building it

Needs Java 17 or newer and the Android SDK.

```
./gradlew testDebugUnitTest
./gradlew assembleDebug
```

The build on GitHub only runs when it's started by hand.

## Thanks to

- [PdfBox-Android](https://github.com/TomRoush/PdfBox-Android), which opens and saves the files
- Liberation, Carlito and Caladea, the free twins of Arial, Times New Roman, Courier New, Calibri and Cambria
- Literata, Atkinson Hyperlegible, JetBrains Mono and Bricolage Grotesque

Their licences are in [`licences`](licences).

## Licence

Made by ItzAeksia. GPL, version 3 or later. See [LICENSE](LICENSE).
