# Journal against its competitors: 24 December 2026

What other journals have that ours (0.1.1) doesn't, asked for by the maintainer, who finds it hard to write
regularly: writing should be easy, and keeping it up should feel rewarding.

**How it was checked:** our side by reading the code. Theirs from web search summaries of store listings, help
pages and reviews, not by running the apps. "Not found" means the search didn't show it, not that it's missing.

Mood tracking was removed on 2026-12-30 (docs/decisions.md), so what this says of moods and faces no longer holds.

## What we already have

One page a day, five moods, photos, questions, a daily reminder, On this day, a calendar, search, a lock,
encryption, and export and import. Google's Pixel Journal was reported to have no export.

## Shipping in 0.2.0

| Gap | Who has it | What we do |
|-----|------------|------------|
| Streak | Day One, Apple Journal, Daylio | Streak and longest streak on the timeline, with the last seven days |
| A missed day | Day One: filling the day in restores the streak | The same, and one missed day in seven is forgiven |
| Milestones | Daylio (achievements) | A word and a new badge at 3, 7, 14, 30, 50 days, each hundred and each year |
| Two-tap entry | Daylio | The faces are on the timeline until today has a page: one tap |
| An easy reminder | All of them | Offered once there's a page; a mood can be chosen in it without opening the app |
| Streaks can be turned off | Apple; Day One can't | Settings > Writing |

Why a missed day is forgiven: in Silverman and Barasch's studies (*On or Off Track*, Journal of Consumer Research,
2023) people whose broken streak was pointed out carried on less than those with an intact one, and being able to
repair it softened that. So the app never announces that a streak has ended.

## Left, in the order suggested

1. **Widget** (Day One, Apple). The spec rules one out, because a diary doesn't belong on the home screen. One
   with only the faces and the streak would show nothing written. The maintainer's call.
2. **Looking back:** mood over a month or year (Daylio's Year in Pixels), days written, words.
3. **Your own questions and templates** (Day One, Diarium, Journey): the same few headings each day.
4. **Reminder on chosen days, or more than one a day** (Apple has a schedule).
5. **Importing** from Day One, Journey and Daylio (Diarium imports several).
6. **Tags or activities** (Daylio, Diarium). The spec leaves labels out on purpose, to stay apart from Notes.
7. **Voice** (Day One, Diarium, Easy Diary): recordings, or dictation. The keyboard already dictates.
8. **Formatting**, places and weather: in the spec's Later list.
9. **Sync** (most of them): needs deciding first, as it would put the text on a server.

Not planned: AI summaries and suggestions from other apps' data (Pixel Journal, Apple), which don't fit an app
that has no network and asks for almost nothing.

## Sources

- [Day One: Journal streaks](https://dayoneapp.com/guides/tips-and-tutorials/journal-streaks/),
  [widgets](https://dayoneapp.com/blog/introducing-widgets/)
- [Apple Journal in iOS 18](https://www.macrumors.com/2024/06/10/ios-18-brings-new-insights-to-journal-app/),
  [Wikipedia](https://en.wikipedia.org/wiki/Journal_(Apple))
- [Daylio](https://en.wikipedia.org/wiki/Daylio)
- [Pixel Journal](https://9to5google.com/2025/11/14/pixel-journal-app-8-9-series/)
- [Diarium](https://flathub.org/apps/com.timopartl.diarium),
  [Easy Diary](https://f-droid.org/en/packages/me.blog.korn123.easydiary)
- [On or Off Track](https://udspace.udel.edu/items/42ce576b-8e1f-429a-8541-e29e48dbcfbb)
