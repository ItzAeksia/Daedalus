# Daedalus

A PDF editor for Android. Open a PDF or a photo of a page, and change the words in it. No ads, no accounts, and it only goes online when you ask it to find a font.

Daedalus is named after the craftsman of Greek myth who built the labyrinth. The icon is delta, the first letter of his name, with a way in to the middle.

> **Test version.** 0.0.5 is for trying out text changes, photos of pages, fonts and hiding things. Get the APK from [Releases](https://github.com/ItzAeksia/Daedalus/releases).

## What it does now

- Opens PDFs from your phone, or shared from another app, including ones with a password you know
- **Tap text to change it.** Fix a typo, date, name or amount, add words or remove them
- Shows before and after, close up, before you keep anything
- Tells you which font it used: the PDF's own, a free twin with the same letter widths, or the closest match
- Amounts in a column stay lined up on the right
- Underlines follow the text they belong to
- **Change words in a scan or photo.** Drag a box round them, type what they say and what they should say. The new words are drawn into the picture with the same font, size, tilt, colour and softness
- **Photograph a page.** Finds the page's corners, flattens it and evens out shadows. Drag the corners if they're off
- **Add new text** anywhere, with a choice of font, size, colour, bold and italic
- **Find fonts** on Fontsource, Google Fonts and Font Squirrel, or add your own `.ttf` file
- **Hide part of a page.** Drag a box over it, and choose Blend in or Black bar
- Undo and redo
- **Never touches your original.** You save a copy, as a PDF or as a picture
- Zoom with two fingers
- 16 themes, 4 fonts and adjustable text size

## What it can't do yet

- Read a scan by itself. Unless the scan can already be searched, you type what the old words say
- Match handwriting, or fonts it doesn't have. It picks the nearest and tells you
- Scan several pages into one PDF, or make a photo searchable
- Right-to-left text
- Hide or change part of a picture stored as JBIG2 or JPEG 2000, or a few other rare kinds. It tells you, and hides nothing
- Push text onto the next line. A longer change moves the rest of that line along, and warns you if it runs out of space
- Adding pictures, comments, forms, signing, merging and splitting. These are planned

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

## How changing words in a picture works

There are no letters in a scan or photo, only dots. So Daedalus:

1. Measures the old ink: its colour, size, tilt and how soft its edges are
2. Writes the old words in every font it has, and picks the one that lands closest
3. Takes the old words out, the same way as Hide
4. Draws the new words into the picture to match

If you can't tell it what the old words say, it can still do it, but you'll need to pick the font yourself.

In made-up test pages printed in a font Daedalus has, it picked the right font family 35 times out of 35, including on blurry, tilted, badly lit photos. Twice it got the bold wrong. For fonts it doesn't have, the result is close but you can tell. Getting the right font fixes that.

## Privacy

Daedalus uses the internet for one thing: finding a font, when you ask it to. It sends the font's name to Fontsource, Google Fonts' files on GitHub or Font Squirrel, and nothing else. Your PDFs and photos never leave your phone.

Photos are taken with your phone's own camera app, so Daedalus has no camera permission.

It keeps a working copy of the open PDF in its own private storage, and deletes it when you close the file. If the app is closed suddenly, the copy is deleted next time you open it.

## Building it

Needs Java 17 or newer and the Android SDK.

```
./gradlew testDebugUnitTest
./gradlew assembleDebug
```

The build on GitHub only runs when it's started by hand.

## Thanks to

- [PdfBox-Android](https://github.com/TomRoush/PdfBox-Android), which opens and saves the files
- Fontsource, Google Fonts and Font Squirrel, for sharing free fonts
- Liberation, Carlito and Caladea, the free twins of Arial, Times New Roman, Courier New, Calibri and Cambria
- Literata, Atkinson Hyperlegible, JetBrains Mono and Bricolage Grotesque

Their licences are in [`licences`](licences).

## Licence

Made by ItzAeksia. GPL, version 3 or later. See [LICENSE](LICENSE).
