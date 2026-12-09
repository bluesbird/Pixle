import { expect, test } from "@playwright/test";
import { errorText } from "../src/api";

test.describe("errorText", () => {
  test("picks the message by error code", () => {
    expect(errorText(404, "practice_not_found")).toContain("practice round has expired");
    expect(errorText(404, "puzzle_not_found")).toContain("No puzzle is available");
    expect(errorText(409, "already_guessed")).toContain("already guessed this person");
  });

  test("falls back to the status for missing or unknown codes", () => {
    expect(errorText(401)).toContain("session is unavailable");
    expect(errorText(422, "something_new")).toContain("Choose a name");
    expect(errorText(404)).toContain("could not be found");
  });

  test("treats anything else as a temporary outage", () => {
    expect(errorText(500)).toContain("temporarily unavailable");
    expect(errorText(503, "database_unavailable")).toContain("temporarily unavailable");
  });
});
