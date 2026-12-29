# Hitokoma

An Android comic reader for your own [Komga](https://komga.org) server, made for reading comics panel by panel. The name
is Japanese for "one panel" (ひとコマ).

A comic page is hard to read on a phone: fit the page to the screen and the lettering is tiny, zoom in and you spend your
time dragging. Hitokoma finds the panels on each page, then moves from one to the next as you tap or swipe.
Detection runs on the phone, so no page is sent to a cloud service.

**Status: early.** The app signs in to a Komga server, browses and searches its series, books and read lists, and pages
through a book. Pinch or double tap to zoom in. While there's a connection, it saves the page you're on in Komga, and it
opens the book there next time. If you left a book open and got further on another device, it offers to go to that page.
Press and hold a book to mark it as read or unread, or use the menu while it's open. You can also read a book incognito,
which doesn't save your progress. The screen stays on while you read, until you haven't touched it for 5 minutes.
There's no webtoon mode yet.

**At the end of a book,** go on as if there were another page. You see what you've finished and the next book in the
series, and going on once more opens it. A book you opened from a read list goes on in that list, also when you come back
to it later from Home, Books or Search. Open it from its series to go on there instead. Going back always leads to where
you opened the first book. If you read incognito, the next book opens incognito too, and the read list isn't remembered.

**To find another part of a book,** drag the slider at the bottom. A small picture shows the page you'd go to. Looking
around doesn't change your progress in Komga: that only happens once you go on to the next page from there. Until you
close the book, a button above the slider takes you back to the page you came from. If you read on meanwhile, the button
also saves your old page again, or marks the book as read if it was before. The button beside the slider shows all pages
as small pictures, and tapping one goes there.

**Home** is where the app opens, so you can carry on reading right away. It has rows of covers that scroll sideways: the
books you're reading, the next book in a series once you've finished one, what's new in Komga, a few series you haven't
started, and the books you finished last. Until you pick a library, they come from all of them.

**Series**, **Books** and **Read lists** are the tabs for browsing. Books has every book, whatever its series. A read list
opens to its books in the order it has in Komga, also those from other libraries.

**To pick a library,** tap the name at the top of any of these tabs, also on Home. All four then show what's in that one,
or in all of them, and the app remembers which you picked. With one library picked, Home leaves out a book you're reading
in another. Pick the same one again to see what's new in it. Home then also has other series you haven't started.

**To find something unread or new,** use the two buttons above Series and Books. The first sorts the list: series by title
and books by series, or both by what was added last or by release date. Series can also go by which was updated last. A
series has the release date of its earliest book. The second shows everything, only what you haven't finished, or only
what you're reading, and it stands out when something is left out. You're reading a series if you've started it and
haven't finished all of its books. The list keeps what it has while you read, so a book you finish stays, with its tick,
and one you start somewhere else isn't added. Pick the library again to load the list again. The app remembers what you
chose for each of the two, in every library, until you sign out.

**Marks on the covers** show how far you are. A finished book has a tick, a started one has a bar, and an unread one has
nothing. The same goes for a series: it has a tick once you've read all of its books. Before that, the bar and the text
below it show how many you've read, such as "5 of 12 read". Komga also counts text ebooks, which the app can't open, and
deleted books until you empty its trash.

**Search** is the magnifying glass at the top of each of these. It finds series, books and read lists by their title while
you type, in all your libraries. Part of a word is enough, and the best match comes first. You see the first 20 of each,
and "Show all" has the rest. Books without pages, such as most novels, are left out. A book's title often doesn't have the
name of its series in it, so to find those books, open the series.

**Guided view** shows one panel at a time, dims the rest of the page and hides the clock and Android's buttons. The
button for it is at the top of an open book, and it stays on for all books until you turn it off. Swipe left or tap the
right side of the screen for the next panel, and swipe right or tap the left side for the previous one. For manga, it's
the other way around. Tap the center to see the whole page, and again to go back to the panel. While you see the whole
page, swiping goes to another page, and you can zoom in by hand. When the app hasn't found the panels on a page or isn't
sure of them, it shows that page whole. On a phone, the button in the corner turns the screen for the panels, even if
your phone is locked to portrait. A book you left in guided view opens at the same panel next time, unless you got
further on another device or finished it.

## What it will do

Browsing, searching, paged reading with zoom, stepping through panels and saving your progress already work. The rest is
planned.

- Home: carry on with what you're reading, and see what's new
- Browse and search the libraries, series, books and read lists on one Komga server
- Guided view: step through a page panel by panel, zooming in on balloons when the text is too small
- Bubble zoom: keep the whole page on screen and tap a balloon to enlarge it
- Normal paged and webtoon reading
- Sync reading progress with Komga, and download books to read offline

It's built for phones running Android 10 or later.

## Screenshots

None yet. They'll go in [docs/screenshots](docs/screenshots).

## Installing

Hitokoma isn't in an app store. [Obtainium](https://github.com/ImranR98/Obtainium) installs it from here, and tells you
when there's a new version:

1. Install Obtainium from [its releases](https://github.com/ImranR98/Obtainium/releases).
2. In Obtainium, tap "Add app", paste `https://github.com/AnDr3w7911/hitokoma` and tap "Add".
3. Install Hitokoma from there. Android first asks whether Obtainium may install apps.

Obtainium picks the right file for your phone. To do without it, download the APK from the
[releases](https://github.com/AnDr3w7911/hitokoma/releases) yourself. Most phones need the one for `arm64-v8a`. You then
also have to look for new versions yourself, and install them over the old one.

## Connecting to Komga

You need Komga 1.20 or newer, its HTTPS address, and the email and password you use for Komga's web page. Hitokoma uses
the email and password only while signing in, to make an API key of its own, and doesn't keep the password. You can also
make an API key yourself, in Komga's web page under your account settings, and paste that in instead.

The key is stored encrypted with the Android Keystore and is only ever sent to that server. Signing out deletes it from
the phone, and removes it from Komga too if Hitokoma made it. That isn't always possible, for example when you sign out
without a connection, uninstall the app without signing out, or lose the connection while signing in. The key then stays
in Komga's list of API keys, as "Hitokoma on" and the phone's model, until you remove it there.

From Android 17, reaching a server on your home network needs a permission, which the app asks for when it's missing.

Debug builds also accept `http://localhost`, to reach a test server on your computer through `adb reverse`.

## How detection works

The code for this is in `:detection`, moved here from a separate prototype. While you read, the app looks at the next
pages and saves what it finds.

1. **Find the panels.** The page is turned to grayscale, shrunk to 384×384 and run through rf-detr-nano, a small object
   detection model trained to find comic panels.
2. **Find the balloons.** A second model, ogkalu's detector-v4-s_int8, looks for speech balloons and lettering at 640 px.
3. **Put them in order.** Panels are sorted into rows, then left to right, or right to left for manga.
4. **Check the result.** If a balloon lies outside every panel, a panel was probably missed, so the reader shows the whole
   page. It does the same if there's something mostly outside the panels that the model is only 30% to 50% sure is one, if
   it's less than 65% sure of any other panel, or if a model fails. But first it tries to show panels as one that lie
   inside something the model is 30% to 50% sure of, and does that if nothing looks wrong then. Usually, those are two
   panels with a balloon over the gap between them.

The models aren't in the APK. Once you've signed in, the app downloads them from GitHub and Hugging Face: 111 MB, only
over Wi-Fi or another connection without a data limit, and 127 MB once they're saved. Android's download manager does
that, so it carries on after a lost connection and while the app is closed. If a download fails, the app waits an hour
before it tries again, or a day if you cancelled it. A file with the wrong hash is refused, and the app waits a week.

Both models run on the CPU with [ONNX Runtime](https://onnxruntime.ai). While a book is open, the app looks at the page on
screen and then at the next ten. It loads those pages early for that, also over mobile data, so it doesn't do the whole
book. While you turn a page or wait for one, it loads no other pages and starts no model.

What was found on a page is saved, so the models don't run for it again. It's saved under a hash of the page's image,
together with the version of the models. So it's still there after a book was moved or renamed in Komga, and a page is
looked at again when its image or the models change. A page is also remembered if Android says that its image is damaged.
Signing out deletes all of this.

If a model can't be loaded or used, that isn't saved, because it's not about the page. The app then stops looking ahead,
and tries again after the next page turn.

By default, ONNX Runtime tells Microsoft how it's used. That's turned off here, in the app and in the tests. Only on
Windows, the tests can't keep it from reporting to Windows that it started.

In the prototype, tested on 50 pages from 23 books:

| Measure | Result |
| --- | --- |
| Panels found | 88% |
| Pages with every panel right | 36 of 50 |
| Typical time per page on a Galaxy S24 Ultra, including decoding | 454 ms |

Manga, borderless or overlapping panels, and dark pages with black gutters are the weak spots.

Step 4 was tried on those pages and on 218 others, and judged by eye. Of the 161 pages with panels in ordinary comics, 27
had something wrong, such as a missed panel. The reader would show 23 of them whole, and 3 with panels shown as one, so
that nothing is missed. Of the 134 that were right, it would also show 3 whole. An old Japanese book with captions
beside its pictures does worse: 29 of its 54 pages with panels are wrong. The reader would show 28 of them whole, but
also 12 of the 25 that are right.

## Building

You need JDK 25 and Android SDK 37.0. If Gradle only finds an older JDK, it downloads 25 itself. Open the folder in
Android Studio, or run:

```
./gradlew assembleDebug testDebugUnitTest :app:lintDebug :data:local:assembleDebugAndroidTest :app:assembleRelease
```

CI runs the same command on every pull request, and on `main` after each merge.

There's one APK for each processor type, in `app/build/outputs/apk`. Most phones need the one for `arm64-v8a`. A debug
build is called "Hitokoma Debug" and can be installed next to a release. A release build is unsigned, and Android
only installs it once you've signed it. [docs/releasing.md](docs/releasing.md) says how a release is made.

| Module | Holds |
| --- | --- |
| `:app` | Screens and navigation. Also saving progress, signing out, downloading the models, looking for panels on the next pages, saving what was found, the panel you left a book at and the read list you read it in, and the rules for saved images and the home network |
| `:data:komga` | Komga API client |
| `:data:local` | The saved server with its encrypted API key and the library you picked, how you want to see the lists, whether guided view is on, and the database with what was found on each page, the panel you left each book at and the read list you read it in. Later also downloads |
| `:reader` | Page renderer and guided view. Later also bubble zoom |
| `:detection` | Runs the models to find panels and balloons, and decides which panels to show in which order |

## Credits

- [Komelia](https://github.com/Snd-R/Komelia) by Snd-R: the panel model and the approach to panel detection
- [ogkalu](https://huggingface.co/ogkalu/comic-text-and-bubble-detector): the speech balloon model
- [RF-DETR](https://github.com/roboflow/rf-detr) by Roboflow: the architecture behind the panel model
- [ONNX Runtime](https://github.com/microsoft/onnxruntime) by Microsoft: runs both models
- [Komga](https://github.com/gotson/komga) by gotson: the server. Hitokoma is a separate project, not affiliated with it

## License

[Apache License 2.0](LICENSE). See [NOTICE](NOTICE) for the models and the work this builds on. The app shows the licenses
of everything it's made with under "Licenses", in the menu at the top of each tab.
