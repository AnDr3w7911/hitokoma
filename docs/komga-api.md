# Komga's API, as Hitokoma uses it

Komga describes its whole API in [openapi.json](https://github.com/gotson/komga/blob/1.30.3/komga/docs/openapi.json) and
on [its website](https://komga.org/docs/openapi/komga-api/). This page covers what those don't make obvious. Everything
here was checked against Komga 1.30.3, in its source or on a real server.

The client is `KomgaApi` in `:data:komga`. Cover and page images go through the same HTTP client.

## Endpoints in use

| For | Request |
| --- | --- |
| Making an API key when signing in | `POST /api/v2/users/me/api-keys` |
| Removing that key when signing out | `DELETE /api/v2/users/me/api-keys/{id}` |
| Checking an address and key before saving them | `GET /api/v2/users/me` |
| Libraries | `GET /api/v1/libraries` |
| Series in one library or in all, recent ones, those read last, and random ones that weren't started | `POST /api/v1/series/list` |
| One series, for its reading direction and how many books are left | `GET /api/v1/series/{id}` |
| Books in a series, the one after another book, those in one library or in all, new ones, and those started or finished | `POST /api/v1/books/list` |
| The next book in each series with a finished one, in one library or in all | `GET /api/v1/books/ondeck` |
| Read lists with a book in one library, or all of them | `GET /api/v1/readlists` |
| Finding series, books and read lists by title | The same three, with a text |
| The books in a read list | `GET /api/v1/readlists/{id}/books` |
| The name of one read list, and which books are in it | `GET /api/v1/readlists/{id}` |
| The book after another one in a read list | `GET /api/v1/readlists/{id}/books/{bookId}/next` |
| How far a book was read, and which series it's in | `GET /api/v1/books/{id}` |
| Saving how far a book was read, or marking it as read | `PATCH /api/v1/books/{id}/read-progress` |
| Marking a book as unread, or resetting its progress | `DELETE /api/v1/books/{id}/read-progress` |
| A book's page list | `GET /api/v1/books/{id}/pages` |
| A page image | `GET /api/v1/books/{id}/pages/{number}` |
| A small picture of a page | `GET /api/v1/books/{id}/pages/{number}/thumbnail` |
| Covers | `GET /api/v1/series/{id}/thumbnail`, `GET /api/v1/books/{id}/thumbnail`, `GET /api/v1/readlists/{id}/thumbnail` |

Every request carries the API key in the `X-API-Key` header, except the one that makes a key, and the one that removes
it again when signing in fails. Those use the email and password. A bad key gives 401. A user without the
`PAGE_STREAMING` role can browse, but gets 403 for page images.

## Making an API key

`POST /api/v2/users/me/api-keys` takes the email and password as HTTP Basic authentication, and a body with the key's
name: `{"comment": "Hitokoma on Pixel 9"}`. The answer has the key's `id` and the `key` itself.

- **Komga accepts the key since 1.20.0.** Versions from 1.12.0 already make keys, but answer 401 to the `X-API-Key`
  header. So try a new key before saving it, and remove it with the password if it doesn't work.
- **The key is only in that answer.** Komga stores a hash, and lists the key as `******`.
- **Names are unique for each user,** ignoring case and spaces around them. A name that's taken gives 400 with `ERR_1034`
  as its `message`. Pick another name then, and leave the old key alone: another phone may be using it.
- **A wrong email or password gives 401.** So does a right one that isn't sent as UTF-8, if it has letters such as "é".
- **On a demo server, only admins can make keys.** Other users get 403.
- **A key can remove itself,** which is how signing out works without the password. The answer is 204, or 401 if the key
  is already gone, like any other request with a key that Komga doesn't know.
- **Signing in with a password also starts a session,** in a `KOMGA-SESSION` cookie. The client keeps no cookies, so
  nothing but the key gives access afterwards.

## Reading progress

`PATCH /api/v1/books/{id}/read-progress` takes `{"page": 7}`, counting from 1, and answers 204 without a body. The saved
page comes back as `readProgress` in a book, and is `null` for a book that wasn't started.

- **Komga decides whether the book is read.** On the last page `completed` becomes true, and on any other false. So
  sending page 1 of a finished book marks it as unfinished.
- **Komga's web reader does that by just opening a finished book,** because it starts at page 1 and sends every page it
  shows. Hitokoma also starts at page 1, but sends nothing until the user turns a page, except for a book with a
  single page. After the last page it sends no earlier one until the book is opened again, so turning back leaves it read.
  Only going on reading in another part of the book ends that. Reading incognito sends nothing at all.
- **A book can be marked as read without knowing its last page,** with `{"completed": true}`. Komga then saves the last
  page itself.
- **Unread and reset are the same.** `DELETE` on the same address removes the progress, and with it the page. It gives 204
  even if there was none.
- **The last request wins.** Komga doesn't compare it with what it has, so an older page that arrives late replaces a
  newer one. Send one at a time. If a book was left open for a while, ask how far Komga has before sending the next page,
  because another device may have got further. The page alone doesn't tell, because a book can be read again.
  `lastModified` in `readProgress` does: every save changes it, also of the same page. It only counts whole seconds.
- **Komga can refuse an older page, but the app doesn't use that yet.** `PUT /api/v1/books/{id}/progression` also takes
  the time of reading, and gives 409 unless that's later than the time Komga has. Three traps: sending the same request
  again also gives 409, a page from a phone whose clock is ahead blocks the others until that time has passed, and after
  `DELETE` there's no time left, so an older page is accepted. A `PATCH` replaces everything, whatever its time.
- **A page outside the book gives 400.** So does any page of an EPUB made of text.
- **A replaced file moves the page.** When the number of pages changes, Komga puts an unfinished book back at page 1 and
  a finished one at its new last page. Don't count on the saved page being inside the book, though.

## Things to watch out for

- **Most addresses outside `/api/` give Komga's web page.** A `GET` answers 200 with HTML, whatever the key, and a `POST`
  gives 405. So an address copied from the browser, such as `https://komga.example.com/dashboard`, answers but doesn't
  work. The app then says to leave out the page at the end. `/opds`, `/sse`, `/kobo` and `/koreader` are different.
- **Ask for images as images.** Page image requests need `Accept: image/*`. With `*/*`, Komga sends the pages of a PDF
  book as PDF files, which Android can't show as images.
- **A page count doesn't mean there are pages.** For an EPUB made of text, `media.pagesCount` is an estimate from the
  size of the text, and the page list is empty. An EPUB has page images only if `media.epubDivinaCompatible` is true.
- **A started book isn't unread.** So `booksUnreadCount` of a series is 0 while the user is still in its last book. All of
  a series is read once `booksReadCount` is as high as `booksCount`. The counts have every book in them: also ebooks made
  of text, and deleted ones until Komga's trash is emptied. A book doesn't come with the counts of its series.
- **A cover can be missing for now.** Komga answers 404 until it has made the cover, so don't cache that answer.
- **A cover can change.** Depending on a library setting, a series shows the cover of its first unread book, so it
  changes as you read. The address stays the same.
- **Pages can change too.** Replacing a book's file, or removing pages in Komga, keeps the book's ID, so the same page
  address can give another image. Komga sends an `ETag` with every image. Send it back as `If-None-Match` before using a
  saved image, and Komga answers 304 if it's still right. Only the search for panels uses a saved page without asking,
  because the reader asks when it shows the page.
- **Small pictures of pages are made again for each request,** from the full page. The `ETag` is worked out from the
  finished picture, so a 304 costs Komga as much as sending it. So the app asks for one at a time while the slider
  is dragged. The overview of all pages asks for up to 4, and only for pages that stay on the screen for a moment. Saved
  ones are used without asking. The app puts the book's `fileLastModified` in the address, as `?file=`, which Komga
  ignores. When the file is replaced, the address changes and the old picture isn't used any more.
- **The date of a page doesn't help.** Pages also come with `Last-Modified`, but Komga ignores `If-Modified-Since` next to
  `If-None-Match`. On its own, with `Accept: image/*`, it gives 500 if the page hasn't changed. So the app only sends
  the `ETag`.
- **Every request with the key counts as a sign-in.** Komga adds a line for each one to the user's authentication
  activity, covers and pages included. So scrolling through a list of 50 books adds more than 50 lines.
- **Lists count from 0, pages from 1.** `page=0` is the first part of a list of series or books. `/pages/1` is the first
  page of a book.
- **Lists can shift.** If something is added while the user scrolls, an item can come back in the next part. If something
  leaves the list, such as a book that's finished in a list of unfinished ones, the next part skips one instead. Every part
  comes with `totalElements`, the length of the whole list. When that has changed, the app goes back until it finds
  something it already has.
- **Deleted items are still listed.** Files that went missing stay in Komga until its trash is emptied. The searches
  leave them out with a `deleted` condition.
- **The next book can be a deleted one,** or one without pages. `/books/ondeck` has the first unread book of each series,
  whatever its state, and no second choice. If the app can't open it, it searches that series for the next one it can.
  A series that's in the middle of a book isn't in `/books/ondeck` at all.
- **`/books/{id}/next` can skip a book.** It has the first book of the series with a higher number. Two books can have the
  same one, because the number may come from the file's own details: an issue and an annual, or a file that was renamed
  and its old copy that's deleted. The app would never get to the second of them. So it searches the series for books with
  that number or a higher one, and takes the one after the book that's open. That also leaves out deleted books.
- **Books with the same number come in any order,** unless there's a second `sort`. For one series, the app sends
  `name,asc`, which is the file name. The API description doesn't have it.
- **A library that's gone isn't an error.** Asking for what's in it gives an empty list. The same goes for a library that
  the user may not see any more.
- **Komga can't leave out ebooks made of text.** A search can ask for `mediaStatus` `READY` and for a `mediaProfile`, but
  an ebook made of images has the same profile. So the app drops the others itself, and asks for more if few are left.
- **Series can be sorted at random,** with `sort=random,asc`. The API description doesn't say so. Every request gives
  another order, so it only works for a list that's loaded in one go. Books can't be sorted that way.
- **Series can be sorted by when they were read,** with `sort=readDate,desc`. The API description leaves that out too. What
  counts is the book in it that was read last, on any device. Series that weren't started come at the end.
- **Books can be sorted by their series,** with `sort=series,metadata.numberSort,asc`, where `asc` counts for both. The
  API description doesn't mention `series` either, but Komga's web page uses it. It's the sort title of the series.
- **An unknown sort order isn't an error.** Komga leaves it out and answers in whatever order it likes.
- **Many series and books have the same date.** Komga saves when something was added in whole seconds, and a scan adds many
  in each. Without another order, what has the same date can come in any order, also in another one for the next part of
  the list. So the app sends a second `sort`, such as `sort=createdDate,desc&sort=metadata.titleSort,asc`.
- **What has no release date comes last,** if the newest is first. The other way around it comes first.
- **A series has the release date of its earliest book.** So one that began long ago stays far down the list, also when it
  gets a new book.
- **`lastModified` of a series follows its files.** It changes when its folder does, such as when a book is added, replaced
  or deleted. Reading it or changing its details in Komga doesn't count.
- **`lastModified` of a book says little.** When a book is added to a series or deleted from it, Komga numbers all of its
  books again, and that changes the date of each. So does working out the hash of a file. The app doesn't offer that order.
- **Not every book is ready.** Only `media.status` of `READY` can be opened. The others are `UNKNOWN` (not analyzed
  yet), `OUTDATED`, `ERROR` and `UNSUPPORTED`.
- **Some formats need converting.** Pages are sent as they're stored. Add `?convert=jpeg` for a format Android 10 can't
  show, such as JPEG XL.
- **Reading direction belongs to the series,** not the book: `LEFT_TO_RIGHT`, `RIGHT_TO_LEFT`, `VERTICAL`, `WEBTOON` or
  empty. A book only has its `seriesId`, so the reader asks for the series too.
- **Komga itself speaks plain HTTP,** on port 25600 unless changed. HTTPS usually comes from a reverse proxy in front of
  it. The address can also have a base path, such as `https://example.com/komga`.

A search body looks like this. `seriesId` works the same way for books, and so does `readStatus`:

```json
{
  "condition": {
    "allOf": [
      { "libraryId": { "operator": "is", "value": "0ABC" } },
      { "deleted": { "operator": "isFalse" } }
    ]
  }
}
```

`readStatus` is `UNREAD`, `IN_PROGRESS` or `READ`. The operator `isNot` works too, so what isn't finished is
`{"operator": "isNot", "value": "READ"}`. For a series, the status comes from its books:

- **`UNREAD`:** none of them was started. That includes a series without books.
- **`READ`:** all of them are finished. That includes ebooks made of text, and deleted ones until Komga's trash is emptied.
- **`IN_PROGRESS`:** anything in between. The user may have finished one book and not be in the middle of any.

The number of a book in its series is `numberSort`. It has `greaterThan`, but nothing for "or the same". So to find books
from a number on, the app puts an `anyOf` in the `allOf`:

```json
{
  "anyOf": [
    { "numberSort": { "operator": "is", "value": 2.0 } },
    { "numberSort": { "operator": "greaterThan", "value": 2.0 } }
  ]
}
```

## Finding titles

`fullTextSearch`, next to the `condition` in a search body, finds series and books by title. For read lists it's the
`search` parameter of `/readlists`. Komga looks this text up in an index with Lucene, and the app writes it in
`SearchText.kt`.

- **The best match comes first, but only without a `sort`.** It still comes in parts, and Komga gives 1000 results at most.
- **All words have to be in the title.** For a series, other titles in its details count too.
- **Every word needs its field before it,** as in `title:batman`. That's `title` for series and books, and `name` for read
  lists. Without it, Komga is content with one part of a word that it splits: "x-men" finds everything with "men" in it,
  and a Japanese title finds others that share two signs with it. It would also look for books by their ISBN.
- **Signs are commands.** A title with `:`, `/`, `?`, `(`, `[`, `"` or `^` in it can find nothing. That isn't an error, but
  an empty list. So are the words `AND`, `OR` and `NOT` in capitals, and with `OR` Komga can find everything. The app puts
  a backslash before each of them, also as in `\AND`.
- **Text without a letter or digit finds everything,** once its signs have a backslash. So the app doesn't ask then. For
  Komga, numbers like "½" and "②" are signs too, and not part of a title.
- **A part of a word needs 3 to 10 letters,** unless it's the whole word. Someone typing "batman year" would see the
  results go away at the "y" and come back at the "a". So when the last word is shorter, the app also asks for words that
  start with it: `(title:batman (title:y OR (title:y*)))`. For a longer word, it also asks for its first and last 10
  letters. Whole words still come first. The brackets around all of it are needed, because Komga adds something to the
  text that finds everything next to an `OR`.
- **Some signs are part of a word.** If there are letters on both sides, `:`, `.` and `'` don't end it, and `_` never
  does. So "re start" doesn't find "Re:Start", and "squid" doesn't find "S.Q.U.I.D.". "L'Extraordinaire" is one word too,
  and it's found by a part of it. But `-` and `/` do end a word.
- **Japanese and Chinese titles are split into every two signs that follow each other,** and a digit after them starts a
  new word. The app doesn't do anything special for that. So "第1" only finds "第10巻" once the 0 is there too, and one sign
  alone doesn't find a title that ends with it.
- **Accents don't matter,** and neither do capitals.
- **A very long text gives an error 400 for read lists,** because it's part of the address. 9000 letters were too many.
  The app sends only the first 100.

## Read lists

- **A read list has its own order, and Komga applies it.** `/readlists/{id}/books` sorts by the place in the list, or by
  release date if the list's `ordered` is false. It ignores `sort`, and only a book search can use another order.
- **A read list belongs to no library.** With `library_id`, `/readlists` has the lists with at least one book in that
  library. They still come with the `bookIds` of all their books that the user may see, also in other libraries. With
  the same parameter, `/readlists/{id}/books` leaves the others out. The app doesn't use it there, because the order
  wouldn't make sense with gaps.
- **Deleted books stay in the list too.** `deleted=false` leaves them out of `/readlists/{id}/books`, but `bookIds` still
  has them. So a list can say it has more books than it shows.
- **The next book in a list can be a deleted one too,** or one without pages. The app then asks for the one after that.
- **The end of a list looks like an error.** Asking for the next book gives 404 after the last one. The same goes for a
  book that isn't in the list, and for a list that's gone. So the app asks for the list first.
- **A cover is made of the first four books,** unless someone uploaded one. Komga makes it again for each request, so it
  takes longer than other covers.
- **Never ask for the cover of a list without books.** Komga (1.30.3) then looks for four books forever. That keeps a
  CPU core busy until Komga is restarted, even after the app has given up. Such lists only exist if "Delete empty read
  lists after scan" is off in Komga's settings, and `/readlists` only has them without `library_id`.

## Staying ready for Komga 2.0

Komga 2.0 removes the endpoints that 1.x marks as deprecated, and may change what IDs look like.

- Don't call a deprecated endpoint. The tempting ones are `GET /api/v1/series`, `GET /api/v1/books` and `GET
  /api/v1/series/{id}/books`; the two `POST …/list` searches replace them.
- Treat IDs as plain text. Don't parse them, sort by them or assume a length.
- Before moving a server to 2.0, run the client against a throwaway 2.0 container.
