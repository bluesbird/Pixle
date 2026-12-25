"""Usernames: the public names of signed-in players."""

import random
import re

from fastapi import Request
from sqlalchemy.exc import IntegrityError

from backend.app.errors import ApiError, ErrorCode
from backend.app.players.browser_sessions import signed_in_player
from backend.app.schemas import SessionOutput


# At most 7 + 1 + 8 characters, so a name with a number appended stays within 20.
ADJECTIVES = (
    "amber", "bold", "brave", "breezy", "bright", "calm", "cheery", "clever", "cosmic", "cozy",
    "curious", "dapper", "eager", "fluffy", "gentle", "giddy", "golden", "happy", "jolly", "keen",
    "kind", "lively", "lucky", "mellow", "merry", "misty", "nimble", "plucky", "polite", "quick",
    "quiet", "rosy", "rustic", "shiny", "sleepy", "snowy", "sunny", "swift", "tidy", "witty",
)
NOUNS = (
    "badger", "bison", "comet", "cricket", "dolphin", "falcon", "ferret", "finch", "fox", "gecko",
    "hedgehog", "heron", "hippo", "koala", "lemur", "lynx", "maple", "meadow", "moose", "narwhal", "otter",
    "owl", "panda", "pebble", "penguin", "puffin", "quokka", "rabbit", "raccoon", "robin", "salmon",
    "seal", "sparrow", "squirrel", "thistle", "tiger", "toucan", "turtle", "walrus", "willow", "wombat",
)
TRIES_WITHOUT_NUMBER = 5
MAX_TRIES = 30
# Matched once spaces are trimmed and collapsed, so words are already separated by single spaces.
USERNAME_PATTERN = re.compile("[A-Za-z0-9 ]{3,20}")
# Two lists, so that names like "grape" or "classic" pass: words that hide inside innocent words block only
# as a whole word (a run of letters), fragments block anywhere in the name.
BLOCKED_WORDS = (
    "anal", "anus", "ass", "beaner", "boob", "boobs", "chink", "chinks", "clit", "cock", "cocks", "cum", "dick",
    "dicks", "fag", "fags", "fuk", "gook", "gooks", "heil", "horny", "incest", "kike", "kikes", "kkk", "milf",
    "molester", "nazi", "nazis", "orgy", "paki", "pakis", "pedo", "pedos", "pussy", "rape", "raped", "raping",
    "rapist", "rapists", "retard", "retarded", "retards", "sex", "sexual", "sexy", "spic", "spics", "tit", "tits",
    "titties", "trannies", "tranny", "twat", "twats", "wank", "wanker", "wankers",
    "arsch", "bumsen", "fick", "ficken", "ficker", "hure", "huren", "muschi", "neger", "nutte", "nutten", "spast",
    "spasti", "titten", "wichse", "wichsen", "wichser",
    "admin", "administrator", "mod", "moderator", "official", "staff", "support", "system",
)
BLOCKED_FRAGMENTS = (
    "asshole", "bastard", "bitch", "blowjob", "cocksuck", "cunt", "dickhead", "dildo", "faggot", "fuck",
    "fvck", "handjob", "jizz", "nigga", "nigger", "pedophil", "penis", "pixle", "porn", "shit", "slut",
    "vagina", "whore",
    "arschloch", "fotze", "hurensohn", "judensau", "kanake", "missgeburt", "scheiss", "schlampe", "schwuchtel",
    "auschwitz", "goebbels", "hakenkreuz", "himmler", "hitler", "holocaust", "meinkampf", "siegheil", "swastika",
)
# Digits that stand in for letters, as in "sh1t".
LETTERS_BY_DIGIT = str.maketrans("01345789", "oieastbg")


def _claim_username(session, player, username):
    """Gives the player the username unless another player has it, ignoring case, and returns whether it did.
    The unique username_key decides whether a name is free."""
    # Flushed first, so the savepoint below holds only the username and nothing else can fail in it.
    session.flush()
    try:
        with session.begin_nested():
            player.username, player.username_key = username, username.lower()
            session.flush()
        return True
    except IntegrityError:
        return False


def assign_random_username(session, player):
    """Gives the player a random "Adjective Noun" username that no other player has, ignoring case.
    After a few taken names, a number is added."""
    for attempt in range(MAX_TRIES):
        username = f"{random.choice(ADJECTIVES)} {random.choice(NOUNS)}".title()
        if attempt >= TRIES_WITHOUT_NUMBER:
            username += f" {random.randint(1, 999)}"
        if _claim_username(session, player, username):
            return
    raise RuntimeError(f"No free username after {MAX_TRIES} tries; add words to backend/app/players/usernames.py")


def _is_blocked(username):
    return (any(word in BLOCKED_WORDS for word in re.findall("[a-z]+", username))
            or any(fragment in username.replace(" ", "") for fragment in BLOCKED_FRAGMENTS))


def clean_username(raw: str) -> str:
    """The username as typed, with its spaces trimmed and collapsed, if it is 3 to 20 letters, digits and spaces
    and nothing on the blocklist. Case is kept."""
    username = " ".join(raw.split())
    if not USERNAME_PATTERN.fullmatch(username):
        raise ApiError(422, ErrorCode.USERNAME_INVALID,
                       "A username has 3 to 20 letters or digits, with single spaces between words")
    lowered = username.lower()
    # Numbers on their own stay numbers, so that "Player 455" passes.
    digits_as_letters = " ".join(word if word.isdigit() else word.translate(LETTERS_BY_DIGIT)
                                 for word in lowered.split())
    if _is_blocked(lowered) or _is_blocked(digits_as_letters):
        raise ApiError(422, ErrorCode.USERNAME_NOT_ALLOWED, "This username is not allowed")
    return username


def rename(session, player, raw: str) -> str:
    """Gives the player the cleaned username and returns it, unless another player has it, ignoring case.
    The caller commits."""
    username = clean_username(raw)
    if not _claim_username(session, player, username):
        raise ApiError(409, ErrorCode.USERNAME_TAKEN, "Another player has this username")
    return username


def change_username(session, request: Request, raw: str) -> SessionOutput:
    """Renames the player this browser is signed in as."""
    username = rename(session, signed_in_player(session, request), raw)
    session.commit()
    return SessionOutput(status="ready", signed_in=True, username=username)
