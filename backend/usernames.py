"""Usernames: the public names of signed-in players."""

import random

from sqlalchemy.exc import IntegrityError


# At most 7 + 1 + 8 characters, so a name with a number appended stays within 20.
ADJECTIVES = (
    "amber", "bold", "brave", "breezy", "bright", "calm", "cheery", "clever", "cosmic", "cozy",
    "curious", "dapper", "eager", "fluffy", "gentle", "giddy", "golden", "happy", "jolly", "keen",
    "kind", "lively", "lucky", "mellow", "merry", "misty", "nimble", "plucky", "polite", "quick",
    "quiet", "rosy", "rustic", "shiny", "sleepy", "snowy", "sunny", "swift", "tidy", "witty",
)
NOUNS = (
    "badger", "bison", "comet", "cricket", "dolphin", "falcon", "ferret", "finch", "fox", "gecko",
    "hedgehog", "heron", "koala", "lemur", "lynx", "maple", "meadow", "moose", "narwhal", "otter",
    "owl", "panda", "pebble", "penguin", "puffin", "quokka", "rabbit", "raccoon", "robin", "salmon",
    "seal", "sparrow", "squirrel", "thistle", "tiger", "toucan", "turtle", "walrus", "willow", "wombat",
)
TRIES_WITHOUT_NUMBER = 5
MAX_TRIES = 30


def assign_random_username(session, player):
    """Gives the player a random "adjective noun" username that no other player has, ignoring case.
    The unique username_key decides whether a name is free. After a few taken names, a number is added."""
    # Flushed first, so the savepoint below holds only the username and nothing else can fail in it.
    session.flush()
    for attempt in range(MAX_TRIES):
        username = f"{random.choice(ADJECTIVES)} {random.choice(NOUNS)}"
        if attempt >= TRIES_WITHOUT_NUMBER:
            username += f" {random.randint(1, 999)}"
        try:
            with session.begin_nested():
                player.username, player.username_key = username, username.lower()
                session.flush()
            return
        except IntegrityError:
            pass
    raise RuntimeError(f"No free username after {MAX_TRIES} tries; add words to backend/usernames.py")
