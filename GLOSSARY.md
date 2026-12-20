# Pixle

A daily guessing game: players name the famous person hidden in a puzzle of increasingly detailed images, using as few attempts as they can. This glossary fixes the words for playing the game and for the people and images it is built from.

## Language

### Puzzles and games

**Puzzle**:
An ordered series of levels, coarsest first, that all hide the same target.
_Avoid_: Asset, asset set, mosaic set

**Daily puzzle**:
The puzzle assigned to one UTC date and shared by every player. Only today's daily puzzle accepts attempts.
_Avoid_: Daily challenge

**Level**:
One image of a puzzle, numbered from 1. Each higher level shows the target in finer detail.
_Avoid_: Reveal level, detail level, detail, stage

**Game**:
One player's play-through of one puzzle, from the first attempt until it is won or lost.
_Avoid_: Round, match, session

**Daily game**:
A player's game of a daily puzzle. A player has at most one daily game per date.

**Practice game**:
A game of a randomly chosen puzzle that earns no score, does not count toward statistics, and is not kept permanently.
_Avoid_: Practice round

**Cycle**:
A shuffled order in which every target becomes the target of a daily puzzle exactly once, one per day, before a new shuffled order begins.
_Avoid_: Rotation, schedule, shuffle

**Pixelated practice**:
A practice game whose levels are increasingly finer pixelations of the target's portrait.
_Avoid_: Random practice, Pixle practice

**Mosaic practice**:
A practice game played on an existing mosaic puzzle.
_Avoid_: Random mosaic

### Attempts

**Attempt**:
One move in a game: either a guess or a skip. An attempt that does not win reveals the next level, if one remains.
_Avoid_: Turn; "guess" when a skip may be meant

**Guess**:
An attempt that names a person from the catalogue. Each person can be guessed at most once per game.

**Skip**:
An attempt that names nobody.
_Avoid_: Pass

**Max attempts**:
The number of attempts a game allows, equal to the number of levels in its puzzle.

**Won**:
Said of a game whose latest guess named the target.

**Lost**:
Said of a game that used every attempt without naming the target.

**Finished**:
Won or lost. The target, its portrait and the score are shown only once a game is finished.
_Avoid_: Completed, solved, over, done

### Scoring

**Score**:
The points a finished daily game earns: 100 for the winning attempt and 100 for each attempt left unused, or zero for a loss. Practice games have no score.
_Avoid_: Result, "points" as a name for the score

**Statistics**:
A player's totals over their finished daily games: games played, games won, and total score.
_Avoid_: Stats, record

**Player**:
An anonymous identity tied to one browser. It has no account, no recovery, and no identity across devices.
_Avoid_: User, account, session

### People

**Person**:
Someone in the catalogue, known by a stable ID and a display name.
_Avoid_: Celebrity, people entry

**Catalogue**:
Every reviewed person who can be guessed and whose portrait can appear in a mosaic. Every target is in the catalogue, but a person in the catalogue need not be a target.
_Avoid_: Catalog, people list, roster

**Target**:
The person a puzzle hides.
_Avoid_: Answer, hidden person, subject, solution

**Alias**:
Any accepted way of naming a person in a guess: their display name, their Wikipedia title, their ID, or a hand-picked nickname. Matching ignores case, accents, punctuation and spacing.
_Avoid_: Byname, nickname

**Portrait**:
A person's reviewed square photograph. It is the source of their mosaics and of their tiles in other mosaics, and it is shown as the original portrait once a game is finished.
_Avoid_: Photo, original image, picture, face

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
