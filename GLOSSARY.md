# Pixle

A daily guessing game: players name the famous person hidden in a puzzle of increasingly detailed images, using as few guesses as they can. This glossary fixes the words for playing the game and for the people and images it is built from.

## Language

### Puzzles and games

**Puzzle**:
An ordered series of levels, coarsest first, that all hide the same target.
_Avoid_: Asset, asset set (for a puzzle; "assets" for its files is fine)

**Daily puzzle**:
The puzzle assigned to one UTC date and shared by every player. Only today's daily puzzle accepts guesses.

**Detail level**:
One image of a puzzle, numbered from 1. A higher detail level shows the target in finer detail, so it is easier. "Level" is the accepted short form in code and the API.
_Avoid_: Reveal level, "level" alone in player-facing text

**Game**:
One player's play-through of one puzzle, from the first guess until it is won or lost.
_Avoid_: Round

**Daily game**:
A player's game of a daily puzzle. A player has at most one daily game per date.

**Practice game**:
A game of a randomly chosen puzzle that earns no score, does not count toward the daily record, and is not kept permanently.
_Avoid_: Practice round

**Picture style**:
How a practice game shows its target: pixelated or as a mosaic. In the Android app, players can change it at any time, and the game stays the same.
_Avoid_: Mode, practice kind

**Cycle**:
A shuffled order in which every target becomes the target of a daily puzzle exactly once, one per day, before a new shuffled order begins.
_Avoid_: Schedule

**Pixelated practice**:
A practice game whose levels are increasingly finer pixelations of the target's portrait.
_Avoid_: Random practice, Pixle practice

**Mosaic practice**:
A practice game played on an existing mosaic puzzle.

### Guesses

**Guess**:
One move in a game: it either names a person from the catalogue or is a skip. A guess that does not win reveals the next level, if one remains. Each person can be guessed at most once per game.
_Avoid_: Attempt, turn

**Skip**:
A guess that names nobody.

**Max guesses**:
The number of guesses a game allows, equal to the number of levels in its puzzle.
_Avoid_: Max attempts

**Won**:
Said of a game whose latest guess named the target.

**Lost**:
Said of a game that used every guess without naming the target.

**Finished**:
Won or lost. The target, its portrait and the score are shown only once a game is finished.
_Avoid_: Completed

### Scoring

**Score**:
The points a finished daily game earns: 100 for the winning guess and 100 for each guess left unused, or zero for a loss. Practice games have no score.
_Avoid_: Result (for the points)

**Daily record**:
A player's totals over their finished daily games: games played, games won, and points earned.
_Avoid_: Statistics, stats

**Win streak**:
The number of consecutive daily puzzles a player has won, up to the latest one. A loss or a daily puzzle not played ends it.
_Avoid_: Streak (alone), playing streak

**Leaderboard**:
The ranking of signed-in players by their total score from daily games.
_Avoid_: Ranking, high scores

**Player**:
Whoever plays: the owner of games and a daily record. A player is either anonymous or signed in.
_Avoid_: User, account, session (for the player; a player session decides which player a browser or app installation plays as)

**Anonymous player**:
A player tied to one browser or app installation, with no linked identity and no way to recover it or use it on another device.

**Signed-in player**:
A player with a linked identity, reachable from any browser or app installation that signs in with it.
_Avoid_: Registered user, member (UI text may still say "account" for a signed-in player's data, as in "Delete account")

**Player session**:
One browser's or one app installation's link to its anonymous player and, while signed in, to its signed-in player. The session cookie identifies it.
_Avoid_: Browser session, login session, device

**Linked identity**:
An external sign-in, such as a Google account, attached to exactly one player.
_Avoid_: Account, login (for the identity)

**Username**:
The public name a signed-in player is shown under on the leaderboard. Every signed-in player has one, chosen at random until they change it.
_Avoid_: Display name, nickname, handle

### Reminders

**Daily reminder**:
An optional notification in the Android app, at a time the player picks, that today's daily puzzle is ready.
_Avoid_: Push notification, alert

### People

**Person**:
Someone in the catalogue, known by a stable ID and a display name.

**Catalogue**:
Every reviewed person who can be guessed and whose portrait can appear in a mosaic. Every target is in the catalogue, but a person in the catalogue need not be a target.
_Avoid_: Catalog

**Target**:
The person a puzzle hides.
_Avoid_: Answer, hidden person

**Alias**:
Any accepted way of naming a person in a guess: their display name, their Wikipedia title, their ID, or a hand-picked nickname. Matching ignores case, accents, punctuation and spacing.
_Avoid_: Byname

**Portrait**:
A person's reviewed square photograph. It is the source of their mosaics and of their tiles in other mosaics, and it is shown as the original portrait once a game is finished.
_Avoid_: Original image

### Puzzle making

**Mosaic**:
An image of the target built from tiles. A pixelated level is not a mosaic.

**Tile**:
One square cell of a mosaic, showing the portrait of a person other than the target. It is the one whose average colour is closest to that part of the target.

**Tile pool**:
Every portrait in the catalogue except the target's.

**Grid**:
The number of cells per side at a level: tiles in a mosaic, or blocks in a pixelated level.

**Credits**:
The attribution for every portrait in the catalogue, listed in full and in a fixed order whatever tiles a puzzle uses, so they never give away the target.
