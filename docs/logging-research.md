# Where was I in my workout?

**Show last time’s numbers beside today’s set.** After a break, can you tell what you did last week, what you’ve done today and which set comes next?

## What lifters liked and what got in the way

With **FitNotes**, one reviewer liked [setting up a program once][fit-start] and then just entering results. Another counted [four taps to return][fit-return] after adding an exercise. [Copying a past workout][fit-copy] let one lifter edit only what changed. Starting from a routine left another correcting every row.

**Strong** earned praise for its [uncluttered log][strong-log], though one reviewer found [set removal hard to discover][strong-remove]. Another liked seeing previous numbers but lost their place when Strong filled in today’s rows too. [Ticking off completed sets][strong-done] helped them pick up where they left off.

**Hevy** reviewers liked [seeing the last workout][hevy-last] and [charts for each lift][hevy-chart]. One couldn’t [leave reps blank][hevy-reps] until finishing a set. Another struggled to [trace a four-rep record to its workout][hevy-record]. One Android user reopened the log at the top. [Others reported different results][hevy-resume].

**Past numbers help when their source is clear.** Even “last time” meant [the last comparable session][hevy-heavy] to one Hevy user alternating heavy and light days, and [the latest set across routines][hevy-latest] to another.

## What to try in the 2.2 mockups

Use the [agreed layout](architecture.md#11-screens) in Kilo, light and dark, with large text.

- **Keep** the [link from chart points to History](strength-history.md#reading-the-chart) in Progress. Try extending it to rep records. Can you tap a four-rep best to open that workout?
- **Improve** Home by putting **Start workout** above scores. Let people [start without a routine][hevy-empty]. With a [draft](workout-guide.md#pause-and-resume), lead with **Resume workout** and return to the unfinished set.
- **Adopt** a dated **Last time** label in Log. Try showing the latest saved session for that lift. Keep **Remove last** visible.
- **Avoid** counting planned sets as done. Keep [Copy last set and Repeat last](workout-guide.md#start-and-add-sets) distinct. Let people leave reps blank until they finish a set.

**Can you do this one-handed?** Last week you squatted 95 lb × 8. Today you did 95 lb × 6. Resume after a break. Tap **Copy last set** once. You should get six reps with last week’s eight still visible. Now change weight and reps in [four taps or fewer](roadmap.md#stage-2-great-logging).

*In January 2027 we selected seven Google Play reviews from 2026 and seven Reddit discussions from 2025–26 about these tasks. Some posts omit the device. These examples can’t tell us how common a problem is.*

[fit-start]: https://play.google.com/store/apps/details?hl=pl&id=com.github.jamesgay.fitnotes&reviewId=d93d1040-7a08-4a7f-9bdc-ed4363b6a500
[fit-return]: https://play.google.com/store/apps/details?gl=us&id=com.github.jamesgay.fitnotes&reviewId=6995e61c-bb22-42a6-8405-db36672bb4e1
[fit-copy]: https://www.reddit.com/r/beginnerfitness/comments/1xs9p8i/comment/19seukecrdc6c/
[strong-log]: https://play.google.com/store/apps/details?gl=gb&hl=en-GB&id=io.strongapp.strong&reviewId=66b56ade-7ba5-4a2d-9748-45019a958eef
[strong-remove]: https://play.google.com/store/apps/details?hl=de&id=io.strongapp.strong&reviewId=85c87bff-c0ee-46a8-91b2-f1c07758da0d
[strong-done]: https://www.reddit.com/r/strongapp/comments/1kriyl9/60_auto_populates_lbs_and_reps/
[hevy-last]: https://play.google.com/store/apps/details?hl=de&id=com.hevy&reviewId=474e3aeb-df01-4df9-ae14-b2147bb10276
[hevy-chart]: https://play.google.com/store/apps/details?id=com.hevy&hl=en_US&reviewId=56c2a24a-d383-48c5-89ca-d2439c687e17
[hevy-reps]: https://play.google.com/store/apps/details?hl=es&id=com.hevy&reviewId=adfb6df9-c1e2-42ee-b037-7b41af604459
[hevy-record]: https://www.reddit.com/r/Hevy/comments/1qt6ru1/search_for_a_set_in_my_workout_history/
[hevy-resume]: https://www.reddit.com/r/Hevy/comments/1q3q3ik/show_current_exercise/
[hevy-heavy]: https://www.reddit.com/r/Hevy/comments/1n9xg37/allow_users_to_toggle_between_previous_and/
[hevy-latest]: https://www.reddit.com/r/Hevy/comments/1op8kup/is_there_a_way_to_get_hevy_to_show_me_my_most/
[hevy-empty]: https://www.reddit.com/r/Hevy/comments/1p0e860/hi_guys_does_anyone_use_start_empty_workout/
