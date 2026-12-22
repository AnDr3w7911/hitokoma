# Komga's API, as Hitokoma uses it

Komga describes its whole API in [openapi.json](https://github.com/gotson/komga/blob/1.30.3/komga/docs/openapi.json) and
on [its website](https://komga.org/docs/openapi/komga-api/). This page covers what those don't make obvious. Everything
here was checked against Komga 1.30.3, in its source or on a real server.

The client is `KomgaApi` in `:data:komga`. Cover and page images go through the same HTTP client.

## Endpoints in use

| For | Request |
| --- | --- |
| Checking the address and key | `GET /api/v2/users/me` |
| Libraries | `GET /api/v1/libraries` |
| Series in a library | `POST /api/v1/series/list` |
| Books in a series | `POST /api/v1/books/list` |
| A book's page list | `GET /api/v1/books/{id}/pages` |
| A page image | `GET /api/v1/books/{id}/pages/{number}` |
| Covers | `GET /api/v1/series/{id}/thumbnail`, `GET /api/v1/books/{id}/thumbnail` |

Every request carries the API key in the `X-API-Key` header. A bad key gives 401. A user without the `PAGE_STREAMING`
role can browse, but gets 403 for page images.

## Things to watch out for

- **Ask for images as images.** Page image requests need `Accept: image/*`. With `*/*`, Komga sends the pages of a PDF
  book as PDF files, which Android can't show as images.
- **A page count doesn't mean there are pages.** For an EPUB made of text, `media.pagesCount` is an estimate from the
  size of the text, and the page list is empty. An EPUB has page images only if `media.epubDivinaCompatible` is true.
- **A cover can be missing for now.** Komga answers 404 until it has made the cover, so don't cache that answer.
- **A cover can change.** Depending on a library setting, a series shows the cover of its first unread book, so it
  changes as you read. The address stays the same.
- **Pages can change too.** Replacing a book's file, or removing pages in Komga, keeps the book's ID, so the same page
  address can give another image. Komga sends an `ETag` with every image, and `Last-Modified` with pages. Send them back
  as `If-None-Match` and `If-Modified-Since` before using a saved image, and Komga answers 304 if it's still right.
- **Lists count from 0, pages from 1.** `page=0` is the first part of a list of series or books. `/pages/1` is the first
  page of a book.
- **Lists can shift.** If something is added while the user scrolls, an item can come back in the next part.
- **Deleted items are still listed.** Files that went missing stay in Komga until its trash is emptied. The searches
  leave them out with a `deleted` condition.
- **Not every book is ready.** Only `media.status` of `READY` can be opened. The others are `UNKNOWN` (not analyzed
  yet), `OUTDATED`, `ERROR` and `UNSUPPORTED`.
- **Some formats need converting.** Pages are sent as they're stored. Add `?convert=jpeg` for a format Android 10 can't
  show, such as JPEG XL.
- **Reading direction belongs to the series,** not the book: `LEFT_TO_RIGHT`, `RIGHT_TO_LEFT`, `VERTICAL`, `WEBTOON` or
  empty.
- **Komga itself speaks plain HTTP,** on port 25600 unless changed. HTTPS usually comes from a reverse proxy in front of
  it. The address can also have a base path, such as `https://example.com/komga`.

A search body looks like this, with `seriesId` in place of `libraryId` for books:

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

## Staying ready for Komga 2.0

Komga 2.0 removes the endpoints that 1.x marks as deprecated, and may change what IDs look like.

- Don't call a deprecated endpoint. The tempting ones are `GET /api/v1/series`, `GET /api/v1/books` and `GET
  /api/v1/series/{id}/books`; the two `POST …/list` searches replace them.
- Treat IDs as plain text. Don't parse them, sort by them or assume a length.
- Before moving a server to 2.0, run the client against a throwaway 2.0 container.
