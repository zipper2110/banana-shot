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

## Development process

Read `docs/development-process.md` before you start. It has the goal, the
steps and the targets, and it wins over older rules in other documents.

- Goal: the user sees each change on the screen as soon as possible, and
  comments on it there. If a rule makes the user wait, the goal wins.
- Write the code, run `mvn compile` on the PC, push, send one line to the
  manager, start the next part at once. Work in small parts that can be seen.
- Never wait for GitHub, a test, a review, a picture or an answer. These run
  at the same time, and you correct a fault on top.
- Exceptions: a change that can damage the data of the user (run the related
  tests first), a change of the sent data (the user decides first), deploys
  and releases (the word of the user).
- For the tests, the test worker and the release check, see
  `docs/check-levels.md`.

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
