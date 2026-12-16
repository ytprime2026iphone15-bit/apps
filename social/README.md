# Social posting handoff — نور القرآن

Three destinations carry the same Quran videos, all under the Google account
ytprime.2026iphone15@gmail.com:

| Destination | Account | URL |
| --- | --- | --- |
| Facebook Page | نور القرآن (page id 61597805963806) | https://www.facebook.com/profile.php?id=61597805963806 |
| Facebook personal profile | Noor Alqraan (id 61597626601471) | https://www.facebook.com/profile.php?id=61597626601471 |
| Instagram | n00r.alquran1 | https://www.instagram.com/n00r.alquran1/ |

Page setup: category منظمة دينية, page type منشئ المحتوى (Creator), logo as profile
picture, the channel banner cropped to 1640x624 as cover. The personal profile has the
same logo and the same cover. Instagram has the same logo and the bio
"قناة نور القرآن — تلاوات قرآنية قصيرة يومية 🕌". No @username is set on the Page, so its
URL is the numeric form.

## Cadence

Two videos a day per destination: 09:00 and 21:00 Cairo. Same videos on all three, in
the channel's publish order, never repeating a video on a destination. Facebook and
Instagram are a curated feed, not a mirror of the channel's six-a-day output: the
backlog is a library, not a debt. Long videos are Facebook-only and only on request —
Instagram cannot take a 34-minute file.

Each destination keeps its own queue position over one shared ordered list, so a
destination that starts later simply lags; it does not skip ahead.

## Queue position (16 Dec 2026, 14:20 Cairo)

Ordered list starts at the channel's newest published Shorts:
1. Al-Ma'arij part 1, ayahs 1-19 (YouTube pIeA28sFW-U, 2:22)
2. Al-Ma'arij part 2, ayahs 20-33 (ADyqnWYf0DY)
3. Al-Ma'arij part 3, ayahs 34-44
4. Ad-Dukhan part 1 (ayahs 1-14), then parts 2-4
5. whatever the publisher publishes next

- Page: posted Al-Ma'arij 1 → https://www.facebook.com/reel/1909338177087479 . Next: part 2.
- Instagram: posted Al-Ma'arij 1 → https://www.instagram.com/n00r.alquran1/reel/DhAkPOco6Ms/ . Next: part 2.
- Personal profile: nothing posted yet. Next: part 1, so it sits one video behind the other two.

The list is rebuilt from the channel feed when a new day's uploads land:
https://www.youtube.com/feeds/videos.xml?channel_id=UCmQ3MfdIS0B4hYuCWtIXq6Q

## Logins (vault item names only, never the password)

- `Facebook ytprime.2026iphone15@gmail.com` — Facebook login, site facebook.com
- `Instagram ytprime.2026iphone15@gmail.com` — Instagram login, site instagram.com
- `Garrebha YouTube Google login` — the ytprime Google account, site google.com

The cloud browser keeps the sessions: config-a holds the Facebook login (and the
ytprime Gmail), config-c holds the Instagram login. Acquire with `--save-cookies` so
the session is written back on release.

## Files

- `caption-template.md` — the caption, licence rules, where the words come from
- `facebook-reel.md` — posting a Reel to the Page and to the personal profile
- `instagram-reel.md` — posting a Reel to Instagram
- `pitfalls.md` — the traps that cost time

## Bios

Same meaning everywhere, but the profile field caps at 101 characters:

- Facebook Page (short description, 105 chars): قناة نور القرآن — تلاوات قرآنية قصيرة يومية مع النص على الشاشة، وتسجيلات كاملة للسور بصوت مقرئين مرخّصين.
- Facebook personal profile (bio, 100 chars, "قناة" dropped to fit): نور القرآن — تلاوات قرآنية قصيرة يومية مع النص على الشاشة، وتسجيلات كاملة للسور بصوت مقرئين مرخّصين.
- Instagram (bio, 150 cap): قناة نور القرآن — تلاوات قرآنية قصيرة يومية 🕌

## Stories

Owned by the follow-on agent from Dec 17; the rules below are kept for reference. This agent posts no stories.

Five a day on the Facebook Page and the personal profile: two in the morning, one midday, two in the evening. Instagram Stories are app-only — the web session has no story creation at all, so Instagram carries reels only.

Assets: a 15-second vertical cut from a point where the ayah text is on screen, same 1080x1920 shape, logo small in a corner only if it does not cover the text; a still frame is acceptable for one of the five. Build them with ffmpeg from the original build files and check each by rendering a frame. Save as /downloads/stories-YYYYMMDD-<label>.mp4.
