import { z } from "zod";

const publicPath = z.string().regex(/^\/puzzles\/[a-f0-9]{24}\/(?:level-\d+\.jpg|credits\.md)$/);
const portraitPath = z.string().regex(/^\/api\/people\/[a-z0-9-]+\/photo$/);
const practiceLevelPath = z.string().regex(/^\/api\/practice\/[a-f0-9]{32}\/level-\d+\.jpg$/);
const creditsPath = z.union([publicPath, z.literal("/api/people")]);
const levelSchema = z.object({
  level: z.number().int().positive(),
  grid: z.number().int().positive(),
  width: z.number().int().positive(),
  height: z.number().int().positive(),
  url: z.union([publicPath, practiceLevelPath]),
});
const roundSchema = z.object({
  date: z.string().regex(/^\d{4}-\d{2}-\d{2}$/),
  puzzle_id: z.string().regex(/^(?:[a-f0-9]{24}|practice-[a-f0-9]{16})$/),
  attempts: z.number().int().nonnegative(),
  max_attempts: z.number().int().positive(),
  level: levelSchema,
  levels: z.array(levelSchema).min(1),
  guesses: z.array(z.discriminatedUnion("skipped", [
    z.object({ attempt: z.number().int().positive(), skipped: z.literal(false), name: z.string(), correct: z.boolean() }),
    z.object({ attempt: z.number().int().positive(), skipped: z.literal(true), correct: z.literal(false) }),
  ])),
  credits_url: creditsPath,
});
const dailyRound = roundSchema.extend({ mode: z.literal("daily"), practice_id: z.undefined() });
const practiceRound = roundSchema.extend({
  mode: z.literal("practice"),
  practice_id: z.string().regex(/^[a-f0-9]{32}$/),
  score: z.undefined(),
});
const playing = {
  status: z.literal("playing"), original_image_url: z.undefined(), answer: z.undefined(), score: z.undefined(),
};
const finished = { status: z.enum(["won", "lost"]), original_image_url: portraitPath, answer: z.string() };
/** The server sends `practice_id` only for practice, and the answer and portrait only once a round is finished. */
export const gameSchema = z.union([
  dailyRound.extend(playing),
  dailyRound.extend({ ...finished, score: z.number().int().nonnegative() }),
  practiceRound.extend(playing),
  practiceRound.extend(finished),
]);
export type Game = z.infer<typeof gameSchema>;
export type FinishedGame = Extract<Game, { status: "won" | "lost" }>;
export const peopleSchema = z.array(z.object({ id: z.string(), name: z.string() }));
export type Person = z.infer<typeof peopleSchema>[number];
export const statsSchema = z.object({
  played: z.number().int().nonnegative(),
  won: z.number().int().nonnegative(),
  total_score: z.number().int().nonnegative(),
});
export type Stats = z.infer<typeof statsSchema>;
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
export type PracticeKind = "random" | "mosaic";

const UNAVAILABLE = "The game service is temporarily unavailable. Please try again.";

/** Messages for the codes in API error responses; see backend/errors.py. */
const MESSAGES_BY_CODE: Partial<Record<string, string>> = {
  session_required: "Your session is unavailable. Enable cookies or clear an expired Pixle session.",
  invalid_request: "Choose a name from the suggestions and try again.",
  unknown_person: "Choose a name from the suggestions and try again.",
  puzzle_not_found: "No puzzle is available for today yet. Please check back soon.",
  not_todays_puzzle: "A new daily puzzle has started. Refresh your progress to play it.",
  practice_not_found: "This practice round has expired. Start a new one, or refresh to return to today's puzzle.",
  practice_unavailable: "Practice is unavailable right now. Please try again later.",
  game_finished: "This round is already finished. Refresh your progress to see the result.",
  already_guessed: "You have already guessed this person. Try another name.",
  request_id_reused: "This guess conflicts with your saved game. Refresh your progress before continuing.",
  image_not_found: "A picture for this round is missing. Please try again later.",
  database_unavailable: UNAVAILABLE,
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
  const maxAttempts = isRead ? 3 : 1;
  let response: Response;
  for (let attempt = 1; ; attempt++) {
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
      if (attempt === maxAttempts) throw new ApiError(0, CONNECTION_LOST);
      await wait(500 * attempt);
    }
  }
  if (!response.ok) {
    const code = await errorCode(response);
    throw new ApiError(response.status, errorText(response.status, code), code);
  }
  let payload: unknown;
  try {
    payload = await response.json();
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

const sessionSchema = z.object({ status: z.literal("ready") });

/** The game endpoints. Writes are sent once; reads retry on network errors (see `request`). */
export const gameApi = {
  startSession: () => request("/api/session", sessionSchema, {}),
  people: () => request("/api/people", peopleSchema),
  stats: () => request("/api/stats/me", statsSchema),
  daily: () => request("/api/puzzles/daily", gameSchema),
  practice: (practiceId: string) => request(`/api/practice/${practiceId}`, gameSchema),
  startPractice: (kind: PracticeKind) => request(`/api/practice/${kind}`, gameSchema, {}),
  guess: (attempt: Pending) => request(
    attempt.mode === "daily" ?
      `/api/puzzles/${attempt.date}/guesses` :
      `/api/practice/${attempt.practice_id}/guesses`,
    gameSchema,
    { guess: attempt.guess, request_id: attempt.request_id },
  ),
  skip: (game: Game, requestId: string) => request(
    game.mode === "daily" ? `/api/puzzles/${game.date}/skip` : `/api/practice/${game.practice_id}/skip`,
    gameSchema,
    { request_id: requestId },
  ),
};
