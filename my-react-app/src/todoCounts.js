// The numbers on the menu's links: what waits for the person signed in (ui-practices P10, P11; DESIGN D-76).
//   the trainer and the assistants   results: tests read, or whose reading failed, to check before publishing
//   a student                        exams: tests not sent yet
// Read when a page opens, every minute, and when the window comes back to the front. Silent when the server can't
// answer: the links then show no number.
import { useEffect, useState } from "react";
import { apiClient } from "./apiClient";
import { useAuth } from "./AuthContext";

const EVERY = 60_000;
const TO_CHECK = ["DRAFT", "EXTRACTION_FAILED"];

// the last numbers, so they don't blink from page to page; only for the same session (AuthContext's user object)
let last = { user: null, counts: {} };

export function useTodoCounts() {
  const { user } = useAuth();
  const [seen, setSeen] = useState(last);
  const active = Boolean(user) && user.role !== "SUPER_ADMIN" && !user.mustChangePassword;

  useEffect(() => {
    if (!active) return undefined;
    let cancelled = false;
    const load = () => document.visibilityState === "visible" && apiClient.get("/api/v1/exams")
      .then(({ data }) => {
        const counts = user.role === "STUDENT"
          ? { exams: data.filter((e) => !e.mySubmission || e.mySubmission.status === "IN_PROGRESS").length }
          : { results: data.filter((e) => TO_CHECK.includes(e.status)).length };
        last = { user, counts };
        if (!cancelled) setSeen(last);
      })
      .catch(() => null);
    load();
    const timer = setInterval(load, EVERY);
    document.addEventListener("visibilitychange", load);
    return () => { cancelled = true; clearInterval(timer); document.removeEventListener("visibilitychange", load); };
  }, [active, user]);

  return seen.user === user ? seen.counts : {};
}
