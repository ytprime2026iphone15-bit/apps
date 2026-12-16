# Pitfalls

- **Instagram "Sharing" is slow.** About 90 seconds for a 5.9MB file. Navigating away while
  it shows "Sharing" kills the post with no error; the profile just stays at zero posts. Wait
  for `Your reel has been shared`.
- **Facebook cover/profile uploads open a native file dialog.** Attach the file with
  `upload-file --ref <button>` instead of clicking first, or the OS dialog sits over the page.
- **Several hidden file inputs break `upload-file`.** On a profile there are up to three
  (`image/*`, `image+video`, `video`). If it reports "no input associated with this ref",
  remove the extras first in the page with a one-line JS snippet, leaving exactly one, then
  attach.
- **Wrong image for the avatar.** Facebook's profile-picture dialog lists the cover artwork
  under uploads as well. Pick the square logo, not the wide banner; if the avatar ends up
  showing the banner text, re-upload the logo and save from the crop step.
- **Composer collapses blank lines.** Bulk fill (`mode=value`) drops single newlines in
  Facebook's and Instagram's editors. Type with `mode=keystrokes`, one chunk per paragraph,
  starting each chunk with a literal newline. `--value-stdin` trims leading and trailing
  newlines, so a leading newline must come from `$'\n...'`, not from the heredoc.
- **15fps and 142 seconds.** Below Meta's recommended 24-60fps and above the Reels API's
  90-second ceiling. Fine in the web composer, would fail through the API or a scheduling
  tool. Never schedule; always post directly.
- **No re-encode.** Post the original build file. A re-encode to hit 24fps would no longer
  match what went to YouTube.
- **Unauthenticated views return HTTP 400.** facebook.com refuses unauthenticated requests
  from the sandbox, and yt-dlp on youtube.com hits "confirm you're not a bot". Verification
  is done signed in, in the cloud browser.
- **Longs do not fit Instagram.** 34-minute files go to Facebook only.
- **Personal profile bio caps at 101 characters.** The Page description takes 255, so the same sentence cannot be identical on both; the profile version drops the leading "قناة".
- **Instagram has no story creation on web.** The signed-in interface offers Home, Reels, Messages, Search, Notifications, New post, Profile, Settings only; "New post" builds feed posts and reels. Stories need the app.
- **Facebook profile composer:** open "بم تفكر؟" (not the صورة/فيديو chip, which opens a native dialog), then إضافة إلى منشورك → صورة/فيديو, attach the file, type the caption, نشر. Video posts on a profile publish as reels.
