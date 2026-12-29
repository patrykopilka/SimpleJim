# Prompts for your AI agents

[AGENTS.md](../AGENTS.md) holds the rules. Codex and Antigravity read it automatically, and Claude Code reads it through `CLAUDE.md`. You only need short prompts.

## Set up a new agent once

1. Connect the tool to GitHub so it can open pull requests and post comments.
2. Give it its own copy of the project in its own folder, such as `SimpleJim-codex` or `SimpleJim-antigravity`. Two agents sharing a folder can overwrite each other.
3. Start a new conversation in that folder and paste:

```text
You are joining SimpleJim, an Android app that several AI agents build together.
Repository: https://github.com/patrykopilka/SimpleJim

1. Confirm this folder is your own copy and no other agent uses it. Get the latest main branch.
2. Read AGENTS.md, docs/architecture.md and docs/roadmap.md in full.
3. Check the open pull requests to see what is already taken.
4. Check that you can open a pull request and post a comment. Don't create anything to test it.
5. Don't change any code yet. Reply with: the rules in your own words, the current stage, which items are free, and anything that blocks you.
```

A good answer names the right stage and says it will not merge without you.

## Everyday prompts

Start a new conversation for each one.

| You want | Prompt |
| --- | --- |
| Something built | `Take the next free roadmap item and follow AGENTS.md.` |
| A specific item | `Take roadmap item 1.4 and follow AGENTS.md.` |
| A review | `Review pull request 41 and follow AGENTS.md.` |
| Review problems fixed | `Address the review on pull request 41 and follow AGENTS.md.` |
| An overview | `What is done, in progress, and waiting for me? Use docs/roadmap.md and the open pull requests.` |
| To merge | `Pull request 41 works on my phone. Check that it meets AGENTS.md, then merge it.` |

Ask a different AI to review than the one that built it.

## Which tool for what

Codex, Antigravity and Claude Code can build, test and review. The normal ChatGPT and Gemini chats suit research, second opinions, and reviews if they are connected to GitHub.
