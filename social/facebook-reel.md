# Posting a Reel on Facebook (Page or personal profile)

Use the original build file, never a re-encode and never a YouTube download. Files arrive
as attachments from the publisher, e.g. `short-70p1.mp4` (1080x1920, H.264, 15fps, AAC,
142.4s, 5.9MB).

Cloud browser: config-a. It holds the Facebook session for ytprime.2026iphone15@gmail.com.
Acquire with `--save-cookies`.

## Which identity is active

The browser keeps whatever identity it last used. `/me` and `facebook.com/` resolve to the
Page when the Page is active. To switch to the personal profile: click the account button
top-left, then `تبديل إلى Noor Alqraan`. To go back to the Page, use the Pages list. Check
the URL after switching: the Page is `profile.php?id=61597805963806`, the profile is
`profile.php?id=61597626601471`.

## Page

1. Open the Page. In the intro column there is a `مقطع ريلز` (Reel clip) button; click it.
2. In the composer click `إضافة فيديو` (add video) and attach the file with
   `upload-file --ref <that button>`. Do not click the button first: clicking opens a native
   file dialog that then sits over the page.
3. Wait for `مقطع ريلز الخاص بك آمن ويمكن نشره!` (the copyright check). Then `التالي` twice:
   the edit screen (trim/captions/music, leave alone), then settings.
4. Type the caption into `صِف مقطع ريلز الخاص بك`. Bulk fill collapses line breaks, so use
   `mode=keystrokes` in small chunks with a literal newline at the start of each chunk.
   Check the stored text before publishing.
5. Audience stays `العامة` (Public). Scheduling stays `نشر الآن`. Click `نشر`.
6. The post appears in the Page feed within a minute; the permalink is
   `https://www.facebook.com/reel/<id>/` (find the `الآن` link on the Page and read its href).

## Personal profile

Video posts on a profile are Reels too. Use the profile's own composer (`صورة/فيديو` or the
`+` create button), attach the file, then the same caption and publish. Confirm which
identity is active before starting, or the post lands on the Page.

## Verifying

Open the reel URL signed in and check three things: the page or profile name, the video
playing with the ayah text, and the caption with the licence block. Unauthenticated views
return HTTP 400 from here, so there is no logged-out check available.

## Personal profile composer detail

`بم تفكر؟` opens the post dialog. Then `إضافة إلى منشورك` → `صورة/فيديو` and attach the file with
`upload-file --ref` on that button. The composer confirms with `صورة/فيديو، تمت إضافة عنصر واحد`.
Caption goes in the same dialog, then `نشر`. The post lands on the profile as a reel and its
permalink is `facebook.com/permalink.php?story_fbid=<id>&id=61597626601471`.
