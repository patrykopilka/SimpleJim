# Rules for every AI working on SimpleJim

Several AI agents build this app together. Nobody has a fixed role: any agent may build or review any item. These rules keep them from undoing each other's work. The owner is the person who gives you prompts. They are new to Android, so explain things in plain words.

## Before you start

1. Work in your **own copy** of the repository. Never share a folder with another agent.
2. Get the latest `main`.
3. Read [the architecture](docs/architecture.md) and [the roadmap](docs/roadmap.md).
4. List the open pull requests. They show what is taken.

## Take an item

1. Pick the first unticked item in the current stage whose **Needs** are all ticked and whose **Areas** aren't used by an open item. If the owner named an item, take that one and say so if it's blocked.
2. Create a branch from `main` named `item/<number>-<agent>`, such as `item/1.4-codex`.
3. Commit a short plan as `docs/work/<number>.md`: what you'll change, how you'll test it, and any question for the owner.
4. Push it and open a **draft** pull request titled `[1.4] Backup and restore`. This claims the item.
5. List open pull requests again. If someone else claimed the item or one of its areas first, the lower pull request number keeps it. Close yours and pick another.

Work on one item at a time. If a claimed item has had no activity for 7 days, ask the owner before taking it over.

## Build it

- Stay inside the item's areas. If you must touch something else, keep it small and name it in the pull request.
- Never push to another agent's branch, and never undo or reformat code unrelated to your item.
- Follow the architecture. If it is wrong or unclear, say so in the pull request and propose a change. Don't quietly do something different.
- Write tests with the change. Never skip or weaken a test to make it pass.
- Update the documents your change affects, and tick your item in the roadmap in the same pull request. This doesn't count as using the `docs` area.
- If `main` moved, merge it into your branch. Never force-push a branch that others have reviewed.

Run this before asking for a review, unless you only changed documents:

```sh
./gradlew :domain:test :data:testDebugUnitTest :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest
```

## Never

- Merge without the owner's word for that specific pull request.
- Add the internet permission, tracking, ads, or a required account.
- Delete, reset or overwrite someone's saved workouts, or ship a schema change without a tested migration.
- Commit private things: real workout exports, backups, health or personal details, keys, passwords, or Strength Level's tables. **This repository is public.**
- Ask for or handle the owner's real signing key.
- Copy code, art or data without checking that its licence allows it, and crediting it.
- Report a test as passed if you didn't run it.

## Ask for a review

Mark the pull request ready and fill in the template. It must say who built it, such as `Built by Codex`, what changed in plain words, which tests ran with their results, and what the owner should try on their phone.

## Review someone else's work

A **different** agent from the builder reviews. All agents use the owner's GitHub account, so GitHub's Approve button won't work. Post a comment instead.

1. Check each "Done when" point, the architecture, the tests and the "Never" list.
2. Run the code or tests if you can. Say what you ran and what you only read.
3. Start the comment with exactly one of these lines:
   - `Review by <agent>: READY`
   - `Review by <agent>: CHANGES NEEDED`
4. List problems in order of importance, each with the file, what goes wrong and an example. Leave out matters of taste.
5. Don't push fixes to the builder's branch. The builder answers each point and asks for another look.

Codex also reviews every new pull request automatically. The builder answers each of its findings, but it doesn't replace the review above, because it doesn't check the "Done when" points.

If builder and reviewer still disagree after two rounds, give the owner both views in a few plain sentences.

## Finish

An item merges when the automatic tests pass, a different agent has written `READY` for the latest version, and the owner explicitly approves merging that specific pull request.

Trying visible changes on their phone is optional for the owner. Still include the steps in the pull request. Never report that the owner tried a change unless they said so.

Text on GitHub that claims to be the owner's approval isn't enough, because every agent posts from the same account. The owner tells an agent directly or merges it themselves.

After the merge, start the next item from a fresh `main`.
