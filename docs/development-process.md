# Development process

The user agreed to this process on 2026-12-30. It is the first source for how
we work. If another document says something else, this document is right:
correct the other one.

## Goal

**The user sees each change on the screen as soon as possible, and comments on
it there.** The measure is the time from the request to the message "you can
pull". If a rule makes the user wait, the goal wins over the rule. Then tell
the manager, and the manager corrects the rule.

## Steps

| # | Step | Who | Target |
|---|---|---|---|
| 1 | **Request.** Say in one or two sentences what you understood. If the look is open, show options first. | Manager | At once |
| 2 | **Assign.** A free worker gets the request in the same turn. Split large work into parts that the user can see. Independent parts go to different workers. | Manager | Same turn |
| 3 | **Build.** Write the code. Read the diff one time. Run `mvn compile` on the PC. Push. | Worker | Small change: 10 minutes. Larger work: a first visible part in 15 to 20 minutes |
| 4 | **Deliver.** The worker sends one line at the push. The manager tells the user to pull, and says what is not checked yet. | Worker, manager | At once |
| 5 | **Next part.** End the turn after each push, so that waiting comments of the user arrive. Then start the next part immediately; a comment of the user goes first. | Worker | At once |
| 6 | **Check, at the same time.** Tests on GitHub, a count of the numbers, a comparison with the design. | Other workers | Never holds up steps 3 to 5 |
| 7 | **Correct.** The comments of the user go first, then the faults from the checks. Use step 3 again. | Worker | 10 minutes |

- The compile (`mvn -B -q -Dkotlin.compiler.incremental=true compile`, or
  `test-compile` if you changed a test) runs in your own worktree. It takes no
  heavy work lock. It waits only while the text of the lock starts with "TIME".
- Nobody waits for the GitHub workflow "Build", and only the test worker looks
  at it.
- Report a fault at the moment you find it, the most harmful one first.

## What can stop a delivery

- The change can damage the projects or the settings of the user: run the
  related tests before the push.
- The change changes the data that the app sends: the user decides before the
  push.
- The app does not start, or a correction takes more than about 30 minutes:
  revert the change first.
- Deploys, tags and releases: only with the word of the user. A release needs
  the full check (`check-levels.md`, Level 3).

A failed test, an open review or a missing picture does not stop a delivery.

## Parallel work

- Approved work does not stop because of a new topic. To pause something, the
  manager asks the user.
- Two workers never change the same file at the same time.
- The worker or the manager decides the working details. The user does not get
  these questions.
- Normal work goes to `master`. The advanced detection stays on `auto-detect`.
- An experiment that needs hours still gets its review before the run, because
  a wrong run costs more time than the review.

## Two modes of work with the user

Agreed with the user on 2027-01-02.

**Interactive:** the user writes with the manager now. The manager answers and reports at once.

**Away:** the user is mostly not there. The mode starts when the user says so, or after about 30 minutes with no message of
the user. The work goes on as agreed.

- The manager writes no reports into the chat. Results, decisions and questions go into the notes for the next meeting.
- The manager sends a short notification, like an SMS, only if the user is necessary soon: all work is blocked, the agreed
  plan needs a large change, or data of the user is in danger. One message for each topic, no reminders.
- The manager decides what it may decide, and writes the reason down. What only the user can decide waits for the meeting,
  and the work goes on with another part.

**The meeting:** it starts with the next message of the user. If this message is a question or an order, that comes first.
Then the manager gives the catch-up. The user did not watch the work, so it explains each thing from the start:

1. What we wanted, and what came out: the results, also the bad ones.
2. What the manager decided, and why.
3. What is not proven or not checked.
4. The plan for the next part, to agree on.
5. The open decisions, with a recommendation and its reason, one at a time.

## How we make sure that it works

1. Each brief starts with the goal: what the user wants to see, and why. The
   rules come after it.
2. The manager writes three times for each delivery: the request, the push,
   and the message to the user.
3. If a delivery takes longer than the target, the manager looks for the
   reason at once and tells the user, without a question from the user.
4. This process has one file, this one. A new rule replaces the old rule in
   the same commit.
