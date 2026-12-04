# Download experience and review criteria

The reader, download library, and background worker use the same Room task. A completed image advances the count only after the original file has been committed to private storage. Each article retains its first enqueue timestamp through retries.

| Interaction | Acceptance criterion |
| --- | --- |
| Archive from a reader | The reader stays open. The archive control disables while pending and the count advances on the page. |
| Wait for a cover | The card reserves its final dimensions and gently pulses until a cover is ready. An image failure remains distinguishable from a pending request. |
| Browse downloads | Ongoing and failed tasks appear under Downloads. Completed tasks appear under Downloaded. Both use the feed cover card, count, title and normal reader. Archived originals remain readable offline. |
| Find an article | Without a query, new starts appear first and progress never moves a card. Source filtering composes with a normalized, ordered-character title search. Tighter matches rank first, with title and key breaking ties. |
| Export an album | The first tap closes the menu and immediately disables repeat actions for that article. Show files processed and report completion or failure. Another album export skips matching published files already present in the destination. |
| Leave the app | Press Home during a multi-image download. With notification permission granted, the notification shows the article and saved/total count. Reopening shows the same task. Denying permission leaves in-app progress available. |
| Read during an archive | Reader, cover, prefetch, and archive requests use a per-source queue. Different sites can progress independently. An active image keeps its slot until it finishes. The next slot goes to the oldest waiting browse request, then to queued archives or speculative prefetches in their arrival order. A shared pending request gains browsing priority while a reader needs it. Site cooldowns still apply. The worker consumes cached originals without decoding and retains a separate durable vault copy. |
| Upgrade | Open a pre-upgrade archive, retry a failed item, and check the original start order. Existing files and task rows remain usable. |

WorkManager already owns persistent archive work. Its foreground worker can keep a user-started transfer running after the activity leaves the screen and publish progress using the dataSync service type. A foreground worker still depends on OS scheduling, battery policy, and Android 16 job quota. A force-stop requires the user to reopen the app. A transfer that needs website verification also needs user interaction. Switching schedulers would add a second persistence and recovery path for older devices. [Android long-running workers](https://developer.android.com/develop/background-work/background-tasks/persistent/how-to/long-running)

## Library and reader controls

Opening the vault from the feed selects Downloaded when it is the only
nonempty tab. Otherwise it opens the last displayed tab, including after an
app restart. The selection stays put while tasks update and when returning
from the reader. In Downloaded, the random draw shows a matching archive's
first locally archived image, title, saved image count and source. Open Article
opens the displayed archive in the offline reader. Reroll picks a different
matching archive when one is available. Closing the preview or returning from
the reader takes you back to the same list.

The article menu can export an archive to an album or CBZ, or delete it after
confirmation. In the fullscreen viewer, the image menu copies the current
image’s original web URL, saves the original, or excludes the image from this
article. Exclusions apply to online and offline reading and subsequent article
exports. Restore individual images from the article menu. Excluding an image
preserves its downloaded file. A full library backup includes both the original
files and the exclusions so they remain reversible after restore.

Swipe horizontally across the feed to select an adjacent visible source. Vertical
scrolling stays with the current feed. The settings gear groups source visibility
and ordering, the PTT score threshold, network and cache preferences, and backup.
The card and reader share a single offline archive task, even while article details
are loading. The download icon starts it. A ring around the pause control shows
progress by saved original; a moving ring indicates pending work. Pausing keeps
saved originals. Resume and retry request missing files. A check marks a completed
archive and disables repeat downloads. The fullscreen save action writes one original to
the document destination chosen by the user.

## Portable backup v1

The ZIP contains a UTF-8 `manifest.json` and the original files under
`vault/<site>/<article>/<file>`. The manifest identifies `kura-library`,
version 1, and records settings, bookmarks, reading history, archive tasks and
items, and each file's SHA-256. It stores logical records independently of
Room's physical schema. Readers ignore additional JSON fields and reject
unsupported versions. A future breaking format needs a reader or migration
for earlier versions. Website cookies and evictable caches stay on the device.

Import stages the files, validates their names, references and checksums, and
shows counts and size for confirmation. After confirmation it builds a separate
database and settings store. A single committed pointer selects the replacement
on next launch. Cancellation and validation failures keep the active library.

## Recovering active archives

Kura checks for unfinished Room tasks when the app starts and when the activity
returns to the foreground. WorkManager's unique work policy keeps any existing
scheduled worker. Scheduling failures and exhausted worker retries leave a
retryable task in the library. On a worker stop, active tasks return to the queue before another worker for
that site can start. Completed originals and explicit pauses are preserved.
User-requested work on Android 12 and later requests expedited scheduling,
with ordinary scheduling when the expedited quota is exhausted.

When a reader, cover or prefetch request successfully loads an original URL,
active archives referencing that URL can copy the original bytes from disk.
Queued archives can also use details resolved by the open reader. Workers copy
available originals before making network requests for the remaining items.
Room updates the saved item and its count in one transaction. Displaying a
thumbnail, decoded bitmap or image from an unrelated article cannot alone
establish an offline copy. Paused archives wait for explicit resume.
