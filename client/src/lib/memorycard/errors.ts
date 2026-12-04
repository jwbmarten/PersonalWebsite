// A refused or failed games API request. `code` is the API's error code (e.g. "player_not_found"),
// "network_error" when the request never completed, or "not_recorded_in_preview" in the
// development preview.
//
// Erasable TypeScript only (Node runs the tests directly).

export class ApiError extends Error {
  readonly status: number;
  readonly code: string;

  constructor(status: number, code: string) {
    super(`${code} (${status})`);
    this.name = "ApiError";
    this.status = status;
    this.code = code;
  }
}

/** A short, safe explanation for an error state. */
export function describeError(error: unknown): string {
  if (error instanceof ApiError) {
    switch (error.code) {
      case "player_not_found":
        return "That player isn't on the public scoreboard.";
      case "puzzle_not_found":
        return "No public results for that puzzle.";
      case "game_not_found":
        return "That game isn't tracked.";
      case "invalid_range":
      case "invalid_date":
        return "That date range isn't valid.";
      case "database_unavailable":
        return "The scoreboard is temporarily unavailable.";
      case "not_recorded_in_preview":
        return "This view isn't part of the recorded preview data.";
      case "network_error":
        return "Couldn't reach the server.";
      default:
        return "Something went wrong loading this panel.";
    }
  }
  return "Something went wrong loading this panel.";
}
