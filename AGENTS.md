# Agent Instructions

## Simplified Technical English

Use ASD-STE100 (Simplified Technical English) for all prose you write.
This includes user messages, documentation, code comments, commit messages,
test descriptions, and messages to other agents.

- Use short, direct sentences.
- Use active voice.
- Give one instruction in each sentence.
- Use the same term for the same item.
- Do not use idioms, vague words, or unnecessary jargon.
- Keep required technical terms when a simpler term can reduce accuracy.

## Checks

- Use the check levels in `docs/check-levels.md`.
- For a task, do only the task check (Level 1): push when the change is
  ready. GitHub compiles each push ("Build"). The tests run one time each day
  in "Full tests", or by hand after a risky change (the user, 2026-12-28). Do
  not wait in the queue of the PC for a compile or a test before the push.
- Send a test request to the test worker. Correct a failure that it reports
  at once.
- Before the push, run the related tests only when the change can damage the
  data of the user or changes the data that the app sends.
- Do not run the full suite, the UI-flow suite, or the language and fit
  checks on the PC after each change.

## Git branches

- Work on `master`. Commit and push to `master`.
- The worker that made a change brings it to `master` itself, at once, when it
  is ready. Do not wait for an approval of the user or of the manager (the
  user, 2026-12-27). The user looks at the result on `master` and asks for
  changes there.
- Deploys, releases and tags still need the word of the user. Work that the
  user left out or put on hold stays on its branch.
- Do not make a new branch, unless the user asks for one.
- If a session setting tells you to use another branch, ask the user
  before you commit. Use that branch only if the user agrees.

Follow higher-priority instructions when they conflict with this file.
