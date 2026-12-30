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

## The idea: delivery first

The user wants to see each change on the screen as soon as possible, and
comments on it there. The time from the request to the screen of the user is
the measure. All rules about checks serve this idea.

- Do not let the work wait for a machine or for a person: a build, a test, a
  review, a picture, an answer. Start the check in the background, and begin
  the next part at once.
- Deliver in small parts. Push each part that the user can see, and report it
  at the push.
- Say what is not checked yet. Do not hold a part back because of it.
- Correct a fault on top, at once.
- If a rule makes the user wait, the rule is wrong for this case: follow the
  idea, and tell the manager.
- The exceptions are changes that can damage the data of the user, sent data,
  deploys and releases.

## Checks

- Use the check levels in `docs/check-levels.md`.
- For a task, do only the task check (Level 1): run `mvn compile` on the PC,
  then push (the user, 2026-12-30). Never wait for GitHub: a compile on the PC
  gives the same answer sooner. The compile does not wait in the queue of the
  heavy work lock. The tests run one time each day in "Full tests", or by hand
  after a risky change (the user, 2026-12-28). Do not run tests before the
  push.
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
