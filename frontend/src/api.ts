import { z } from "zod";

const publicPath = z.string().regex(/^\/puzzles\/[a-f0-9]{24}\/(?:level-\d+\.jpg|credits\.md)$/);
const portraitPath = z.string().regex(/^\/api\/people\/[a-z0-9-]+\/portrait$/);
const practiceLevelPath = z.string().regex(/^\/api\/practice\/[a-f0-9]{32}\/level-\d+\.jpg$/);
const creditsPath = z.union([publicPath, z.literal("/api/people")]);
const levelSchema = z.object({
  level: z.number().int().positive(),
  grid: z.number().int().positive(),
  width: z.number().int().positive(),
  height: z.number().int().positive(),
  url: z.union([publicPath, practiceLevelPath]),
});
const gameFields = z.object({
  date: z.string().regex(/^\d{4}-\d{2}-\d{2}$/),
  puzzle_id: z.string().regex(/^(?:[a-f0-9]{24}|practice-[a-f0-9]{16})$/),
  guesses_used: z.number().int().nonnegative(),
  max_guesses: z.number().int().positive(),
  level: levelSchema,
  levels: z.array(levelSchema).min(1),
  guesses: z.array(z.discriminatedUnion("skipped", [
    z.object({ number: z.number().int().positive(), skipped: z.literal(false), name: z.string(), correct: z.boolean() }),
    z.object({ number: z.number().int().positive(), skipped: z.literal(true), correct: z.literal(false) }),
  ])),
  credits_url: creditsPath,
});
const dailyGame = gameFields.extend({ mode: z.literal("daily"), practice_id: z.undefined() });
const practiceGame = gameFields.extend({
  mode: z.literal("practice"),
  practice_id: z.string().regex(/^[a-f0-9]{32}$/),
  pixelated_levels: z.array(levelSchema).min(1),
  score: z.undefined(),
});
const playing = {
  status: z.literal("playing"), portrait_url: z.undefined(), target_name: z.undefined(), score: z.undefined(),
};
const finished = { status: z.enum(["won", "lost"]), portrait_url: portraitPath, target_name: z.string() };
/** The server sends `practice_id` and `pixelated_levels` only for practice, and the target's name and portrait only once a game is finished. */
export const gameSchema = z.union([
  dailyGame.extend(playing),
  dailyGame.extend({ ...finished, score: z.number().int().nonnegative() }),
  practiceGame.extend(playing),
  practiceGame.extend(finished),
]);
export type Game = z.infer<typeof gameSchema>;
export type FinishedGame = Extract<Game, { status: "won" | "lost" }>;
export const peopleSchema = z.array(z.object({ id: z.string(), name: z.string() }));
export type Person = z.infer<typeof peopleSchema>[number];
export const dailyRecordSchema = z.object({
  played: z.number().int().nonnegative(),
  won: z.number().int().nonnegative(),
  total_score: z.number().int().nonnegative(),
  win_streak: z.number().int().nonnegative(),
});
export type DailyRecord = z.infer<typeof dailyRecordSchema>;
/** The top 50 rows by rank, then the own row if it ranks below them. A row needs a finished daily game. */
export const leaderboardSchema = z.object({
  rows: z.array(dailyRecordSchema.extend({
    rank: z.number().int().positive(),
    username: z.string().min(1),
    played: z.number().int().positive(),
  })),
  own_rank: z.number().int().positive().nullable(),
});
export type Leaderboard = z.infer<typeof leaderboardSchema>;
export const pendingSchema = z.discriminatedUnion("mode", [
  z.object({
    mode: z.literal("daily"),
    date: z.string().regex(/^\d{4}-\d{2}-\d{2}$/),
    guess: z.string().min(1).max(200),
    request_id: z.string().uuid(),
  }),
  z.object({
    mode: z.literal("practice"),
    practice_id: z.string().regex(/^[a-f0-9]{32}$/),
    guess: z.string().min(1).max(200),
    request_id: z.string().uuid(),
  }),
]);
export type Pending = z.infer<typeof pendingSchema>;
export type PracticeKind = "pixelated" | "mosaic";
const sessionSchema = z.discriminatedUnion("signed_in", [
  z.object({ status: z.literal("ready"), signed_in: z.literal(false), username: z.null() }),
  z.object({ status: z.literal("ready"), signed_in: z.literal(true), username: z.string().min(1) }),
]);
export type Session = z.infer<typeof sessionSchema>;

const UNAVAILABLE = "The game service is temporarily unavailable. Please try again.";

/** Messages for the codes in API error responses; see backend/app/errors.py. */
const MESSAGES_BY_CODE: Partial<Record<string, string>> = {
  session_required: "Your session is unavailable. Enable cookies or clear an expired Pixle session.",
  invalid_request: "Choose a name from the suggestions and try again.",
  unknown_person: "Choose a name from the suggestions and try again.",
  puzzle_not_found: "No puzzle is available for today yet. Please check back soon.",
  not_todays_puzzle: "A new daily puzzle has started. Refresh your progress to play it.",
  practice_not_found: "This practice game has expired. Start a new one, or refresh to return to today's puzzle.",
  practice_unavailable: "Practice is unavailable right now. Please try again later.",
  game_finished: "This game is already finished. Refresh your progress to see the result.",
  already_guessed: "You have already guessed this person. Try another name.",
  request_id_reused: "This guess conflicts with your saved game. Refresh your progress before continuing.",
  image_not_found: "A picture for this game is missing. Please try again later.",
  database_unavailable: UNAVAILABLE,
  sign_in_failed: "Signing in with Google did not work. Please try again.",
  sign_in_unavailable: "Signing in is unavailable right now. You can keep playing without signing in.",
  sign_in_required: "Sign in first, then try again.",
  username_invalid: "Use 3 to 20 letters or digits, with single spaces between words.",
  username_not_allowed: "This username is not allowed. Please choose another one.",
  username_taken: "Another player already has this username. Try a different one.",
  app_outdated: "This version of Pixle is too old. Please update the app.",
};

/** Fallbacks for responses without a known code, such as from a proxy. */
const MESSAGES_BY_STATUS: Partial<Record<number, string>> = {
  401: MESSAGES_BY_CODE.session_required,
  404: "The requested game could not be found. Refresh your progress.",
  409: MESSAGES_BY_CODE.request_id_reused,
  422: MESSAGES_BY_CODE.invalid_request,
};

const CONNECTION_LOST = "Connection interrupted. Your progress is safe. Please try again.";

export function errorText(status: number, code?: string) {
  return (code ? MESSAGES_BY_CODE[code] : undefined) ?? MESSAGES_BY_STATUS[status] ?? UNAVAILABLE;
}

export class ApiError extends Error {
  constructor(public status: number, message: string, public code?: string) {
    super(message);
  }
}

async function errorCode(response: Response) {
  try {
    const body: unknown = await response.json();
    return typeof body === "object" && body !== null && "code" in body && typeof body.code === "string" ?
      body.code : undefined;
  } catch {
    return undefined;
  }
}

function wait(ms: number) {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

async function request<T>(path: string, schema: z.ZodType<T>, body?: unknown): Promise<T> {
  const isRead = body === undefined;
  const maxTries = isRead ? 3 : 1;
  let response: Response;
  for (let tries = 1; ; tries++) {
    try {
      response = await fetch(path, {
        credentials: "same-origin",
        ...(body === undefined ? {} : {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify(body),
        }),
        signal: AbortSignal.timeout(20000),
      });
      break;
    } catch {
      if (tries === maxTries) throw new ApiError(0, CONNECTION_LOST);
      await wait(500 * tries);
    }
  }
  if (!response.ok) {
    const code = await errorCode(response);
    throw new ApiError(response.status, errorText(response.status, code), code);
  }
  let payload: unknown;
  try {
    if (response.status !== 204) payload = await response.json();
  } catch {
    throw new ApiError(502, "The game service returned an unreadable response. Please try again.");
  }
  const parsed = schema.safeParse(payload);
  if (!parsed.success) throw new ApiError(502, "The game service returned unexpected data. Please try again.");
  return parsed.data;
}

export function errorMessage(error: unknown) {
  return error instanceof Error ? error.message : "Something went wrong. Please try again.";
}

/** The game endpoints. Writes are sent once; reads retry on network errors (see `request`). */
export const gameApi = {
  startSession: () => request("/api/session", sessionSchema, {}),
  signOut: () => request("/api/sign-out", z.undefined(), {}),
  changeUsername: (username: string) => request("/api/me/username", sessionSchema, { username }),
  deleteAccount: () => request("/api/me/delete", z.undefined(), {}),
  people: () => request("/api/people", peopleSchema),
  dailyRecord: () => request("/api/daily-record", dailyRecordSchema),
  leaderboard: () => request("/api/leaderboard", leaderboardSchema),
  daily: () => request("/api/puzzles/daily", gameSchema),
  practice: (practiceId: string) => request(`/api/practice/${practiceId}`, gameSchema),
  startPractice: (kind: PracticeKind) => request(`/api/practice/${kind}`, gameSchema, {}),
  guess: (pending: Pending) => request(
    pending.mode === "daily" ?
      `/api/puzzles/${pending.date}/guesses` :
      `/api/practice/${pending.practice_id}/guesses`,
    gameSchema,
    { guess: pending.guess, request_id: pending.request_id },
  ),
  skip: (game: Game, requestId: string) => request(
    game.mode === "daily" ? `/api/puzzles/${game.date}/skip` : `/api/practice/${game.practice_id}/skip`,
    gameSchema,
    { request_id: requestId },
  ),
};
