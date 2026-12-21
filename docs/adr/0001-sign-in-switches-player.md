# Signing in switches the browser's player instead of merging players

Signing in with a linked identity that already belongs to a player switches the browser to that player and leaves the browser's anonymous player untouched; signing out (or deleting the account) switches back to it. Only a new linked identity claims the browser's anonymous player, which then becomes the signed-in player with all its games. The one exception is today's daily game: if the signed-in player has none, the anonymous player's game for today moves over, so a player cannot learn the target anonymously and replay it signed in.

## Considered Options

- **Merge every anonymous player into the signed-in player on sign-in.** Rejected: two daily records cannot be added without double-counting dates, and the leaderboard would reward playing on several browsers.
- **Discard the anonymous player on sign-in.** Rejected: sign-out could not restore it, and a player would lose history by signing in on a borrowed browser.

## Consequences

A player is no longer identified by its cookie token. A browser session records both the browser's anonymous player and, while signed in, its signed-in player, so signing out only clears the second. One signed-in player can be reached from browser sessions in many browsers.
