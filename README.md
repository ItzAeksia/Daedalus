# Daedalus

A PDF editor for Android. Open a PDF, tap some text and change it. No ads, no accounts, no internet access.

Daedalus is named after the craftsman of Greek myth who built the labyrinth. The icon is delta, the first letter of his name, with a way in to the middle.

> **Test version.** 0.0.2 is for trying out text changes and hiding things on real PDFs. Get the APK from [Releases](https://github.com/ItzAeksia/Daedalus/releases).

## What it does now

- Opens PDFs from your phone, or shared from another app, including ones with a password you know
- **Tap text to change it.** Fix a typo, date, name or amount, add words or remove them
- Shows before and after, close up, before you keep anything
- Tells you which font it used: the PDF's own, a free twin with the same letter widths, or the closest match
- Amounts in a column stay lined up on the right
- Underlines follow the text they belong to
- **Hide part of a page.** Drag a box over it, and choose Blend in or Black bar
- Undo and redo
- **Never touches your original.** You save a copy
- Zoom with two fingers
- 16 themes, 4 fonts and adjustable text size

## What it can't do yet

- Change words in a scan, because they're part of a picture. You can hide them, though
- Right-to-left text
- Hide part of a picture stored as JBIG2 or JPEG 2000, or a few other rare kinds. It tells you, and hides nothing
- Push text onto the next line. A longer change moves the rest of that line along, and warns you if it runs out of space
- Pictures, comments, forms, signing, merging and splitting. These are planned

PDFs locked against changes by whoever made them stay locked. Changing a digitally signed PDF breaks its signature, so the app warns you first.

If you open a file using its owner's password, the copy you save uses that password for opening too.

## How the editing works

Most free tools rebuild the whole page to change one word, which can shift or damage everything else on it. Daedalus finds the few instructions that draw the letters you changed, and replaces only those. The rest of the page's drawing instructions stay exactly as they were.

It was checked on 30 PDFs with 77 changes. 75 worked. The other 2 were in a file whose hidden text is scrambled. In a wider check of 92 PDFs, 76 single-letter changes worked and none disturbed the rest of the page. The others were scans, locked files, or text Daedalus couldn't find or read.

## How hiding works

A white box on top of something often shows, because most paper isn't pure white, and the words can still be copied from underneath. Daedalus removes what's there instead:

- **Text** is deleted, along with links, form boxes and any second copy kept for screen readers. The background is left alone, so there's nothing to mismatch
- **Scans and photos** are changed in the picture itself. The gap is filled with the colour, shading and grain of the paper around it, and every other part of the picture stays exactly as it was
- **Searchable text behind a scan** is deleted too

It works on one page at a time, so check for the same words on other pages. It warns you if they're in the file's title or contents list. Over a photo, pattern or strong shadow, a mark may still show, so look at the before and after.

It was tried on 18 test scans, with white, cream, grey, grainy and shaded paper.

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
