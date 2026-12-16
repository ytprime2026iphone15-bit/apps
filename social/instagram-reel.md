# Posting a Reel on Instagram (n00r.alquran1)

Same original build file as Facebook. Cloud browser: config-c, which holds the Instagram
session. Acquire with `--save-cookies`.

1. Open `https://www.instagram.com/n00r.alquran1/` and click `New post`.
2. In the dialog click `Select from computer` and attach the file with
   `upload-file --ref <that button>`. Do not click the button first.
3. A notice may appear: "Video posts are now shared as reels". `OK` can close the whole
   composer — if that happens, click `New post` again and choose `Cancel` on the
   "Discard post?" prompt to get back to the upload you already made.
4. `Next` on the Crop screen, `Next` on the Edit screen. Both are small arrow buttons top
   right; find them by role=button and text `Next`.
5. Type the caption into `Add a caption...` with `mode=keystrokes` in chunks (bulk fill
   collapses line breaks). Confirm the stored text.
6. Click `Share`. Then wait for `Your reel has been shared` — it took about 90 seconds on
   the first post. Do not navigate away before that message; leaving cancels the upload
   silently and the profile still shows zero posts.
7. The permalink is `https://www.instagram.com/n00r.alquran1/reel/<code>/`, found as the
   first post link on the profile.

## Profile setup (done once, for reference)

`Settings → Edit profile`: the photo needs the file attached to the `Change photo` input and
then `Submit` pressed; if the avatar still shows the default, the upload had not registered
when Submit ran. The bio is edited in the same dialog. Website links can only be changed in
the mobile app.
