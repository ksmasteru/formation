// AskChat.jsx
// The Q&A widget behind the /ask page: a question about the course documents, answered from
// them only (POST /api/v1/ask, the RAG). Kept apart from Ask.jsx so it can sit in tighter
// spaces (compact) without the full-page Layout. fileId scopes the question to one document.
import { useEffect, useLayoutEffect, useRef, useState } from "react";
import { apiClient } from "./apiClient";

// what the backend answers when nothing in the documents bears on the question
const NO_ANSWER = "null";
const NO_ANSWER_TEXT = "Les documents de la formation ne traitent pas cette question.";

function UserAvatar() {
  return (
    <div className="flex h-7 w-7 shrink-0 items-center justify-center rounded-full bg-slate-700 text-xs font-medium text-white dark:bg-slate-600">
      You
    </div>
  );
}

function AssistantAvatar() {
  return (
    <div className="flex h-7 w-7 shrink-0 items-center justify-center rounded-full bg-indigo-600 text-white">
      <svg xmlns="http://www.w3.org/2000/svg" width="15" height="15" viewBox="0 0 24 24" fill="none"
        stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
        <path d="M12 2a5 5 0 0 0-5 5v2a5 5 0 0 0 10 0V7a5 5 0 0 0-5-5Z" />
        <path d="M8 14v1a4 4 0 0 0 8 0v-1" />
        <path d="M12 19v3M9 22h6" />
      </svg>
    </div>
  );
}

function TypingDots() {
  return (
    <span className="inline-flex items-center gap-1 py-1">
      <span className="h-1.5 w-1.5 animate-bounce rounded-full bg-slate-400 [animation-delay:-0.3s]" />
      <span className="h-1.5 w-1.5 animate-bounce rounded-full bg-slate-400 [animation-delay:-0.15s]" />
      <span className="h-1.5 w-1.5 animate-bounce rounded-full bg-slate-400" />
    </span>
  );
}

// compact=true trims the hero copy/padding down for narrow use; emptyTitle / emptyHint /
// placeholder replace the default words
export default function AskChat({ compact = false, fileId, fileName, emptyTitle, emptyHint, placeholder }) {
  const [messages, setMessages] = useState([]); // { role: "user" | "assistant", text }
  const [question, setQuestion] = useState("");
  const [isStreaming, setIsStreaming] = useState(false);
  const [errorMessage, setErrorMessage] = useState(null);
  const abortControllerRef = useRef(null);
  const bottomRef = useRef(null);
  const textareaRef = useRef(null);

  useEffect(() => {
    bottomRef.current?.scrollIntoView({ behavior: "smooth" });
  }, [messages]);

  useEffect(() => () => abortControllerRef.current?.abort(), []);

  // Auto-grow the textarea with content, like ChatGPT's composer.
  useLayoutEffect(() => {
    const el = textareaRef.current;
    // hidden (inside a tab that isn't shown): it would measure 0 and collapse
    if (!el || el.offsetParent === null) return;
    el.style.height = "auto";
    el.style.height = `${Math.min(el.scrollHeight, compact ? 120 : 200)}px`;
  }, [question, compact]);

  async function sendQuestion() {
    const trimmed = question.trim();
    if (!trimmed || isStreaming) return;

    setErrorMessage(null);
    setQuestion("");
    setMessages((prev) => [...prev, { role: "user", text: trimmed }, { role: "assistant", text: "" }]);
    setIsStreaming(true);

    const controller = new AbortController();
    abortControllerRef.current = controller;

    try {
      // through apiClient, so an expired access token is refreshed and the question resent
      const { data } = await apiClient.post("/api/v1/ask", { question: trimmed, fileId }, { signal: controller.signal });
      // AiResponse: { answer: [{ key, answer }], askInteractionId, answerCount }, one answer keyed "-"
      const text = (data?.answer ?? [])
        .map((item) => (item.answer?.trim() === NO_ANSWER ? NO_ANSWER_TEXT : item.answer))
        .filter(Boolean)
        .join("\n\n");

      setMessages((prev) => {
        const next = [...prev];
        next[next.length - 1] = {
          ...next[next.length - 1],
          text: text || "Aucune réponse n’a été renvoyée.",
        };
        return next;
      });
    } catch (err) {
      if (err.code === "ERR_CANCELED") return;
      // the backend reports failures with a status and an ErrorFormat body: show its message
      setErrorMessage(err.response?.data?.message || "Une erreur est survenue. Réessayez.");
      // Drop the optimistic assistant bubble so it doesn't sit there empty.
      setMessages((prev) => {
        const last = prev[prev.length - 1];
        return last?.role === "assistant" && !last.text ? prev.slice(0, -1) : prev;
      });
    } finally {
      setIsStreaming(false);
    }
  }

  function handleSubmit(event) {
    event.preventDefault();
    sendQuestion();
  }

  function handleKeyDown(event) {
    if (event.key === "Enter" && !event.shiftKey) {
      event.preventDefault();
      sendQuestion();
    }
  }

  const isEmpty = messages.length === 0;

  return (
    <div className="flex h-full flex-col bg-white dark:bg-slate-900">
      {isEmpty ? (
        <div className={`flex flex-1 flex-col items-center justify-center ${compact ? "px-3 text-center" : "px-4"}`}>
          <h1 className={compact
            ? "text-sm font-semibold text-slate-800 dark:text-slate-100"
            : "text-3xl font-semibold text-slate-800 dark:text-slate-100"}>
            {emptyTitle ?? (compact ? (fileName ? `Question sur ${fileName}` : "Question sur les documents") : "Que voulez-vous savoir ?")}
          </h1>
          {(emptyHint || !compact) && (
            <p className="mt-2 text-sm text-slate-400 dark:text-slate-500">
              {emptyHint ?? "Posez une question sur les documents de la formation. La réponse vient de ces documents uniquement."}
            </p>
          )}

          <div className={compact ? "mt-4 w-full" : "mt-8 w-full max-w-2xl"}>
            <Composer
              compact={compact}
              fileName={fileName}
              question={question}
              setQuestion={setQuestion}
              isStreaming={isStreaming}
              onSubmit={handleSubmit}
              onKeyDown={handleKeyDown}
              textareaRef={textareaRef}
              placeholder={placeholder}
            />
          </div>
        </div>
      ) : (
        <>
          <div className="flex-1 overflow-y-auto">
            <div className={compact ? "px-3 py-4" : "mx-auto max-w-3xl px-4 py-8"}>
              <div className="space-y-6">
                {messages.map((message, index) => {
                  const isLast = index === messages.length - 1;
                  const isPendingAssistant =
                    message.role === "assistant" && isLast && isStreaming && !message.text;

                  return (
                    <div key={index} className="flex items-start gap-3">
                      {!compact && (message.role === "user" ? <UserAvatar /> : <AssistantAvatar />)}

                      {message.role === "user" ? (
                        <div className={`ml-auto whitespace-pre-wrap rounded-2xl bg-slate-100 px-4 py-2.5 text-sm text-slate-900 dark:bg-slate-800 dark:text-slate-100 ${compact ? "max-w-full" : "max-w-[75%]"}`}>
                          {message.text}
                        </div>
                      ) : (
                        <div className="min-w-0 flex-1 whitespace-pre-wrap pt-1 text-sm leading-relaxed text-slate-800 dark:text-slate-100">
                          {isPendingAssistant ? <TypingDots /> : message.text}
                          {isLast && isStreaming && message.text && (
                            <span className="ml-0.5 inline-block h-4 w-1.5 translate-y-0.5 animate-pulse bg-slate-400" />
                          )}
                        </div>
                      )}
                    </div>
                  );
                })}
                <div ref={bottomRef} />
              </div>
            </div>
          </div>

          <div className={`border-t border-slate-100 dark:border-slate-800 ${compact ? "px-3 py-3" : "px-4 py-4"}`}>
            <div className={compact ? "" : "mx-auto max-w-3xl"}>
              {errorMessage && (
                <p className="mb-3 rounded-md border border-red-200 bg-red-50 px-3 py-2 text-sm text-red-700 dark:border-red-900 dark:bg-red-950 dark:text-red-300">
                  {errorMessage}
                </p>
              )}
              <Composer
                compact={compact}
                fileName={fileName}
                question={question}
                setQuestion={setQuestion}
                isStreaming={isStreaming}
                onSubmit={handleSubmit}
                onKeyDown={handleKeyDown}
                textareaRef={textareaRef}
                placeholder={placeholder}
              />
            </div>
          </div>
        </>
      )}
    </div>
  );
}

// Small "attached file" pill, chatbot-style, that sits right above the
// input box whenever the conversation is scoped to a specific document.
function FileScopeChip({ name }) {
  return (
    <div className="mb-2 inline-flex max-w-full items-center gap-1.5 rounded-full border border-slate-200 bg-slate-50 px-2.5 py-1 text-xs text-slate-600 dark:border-slate-700 dark:bg-slate-800 dark:text-slate-300">
      <svg xmlns="http://www.w3.org/2000/svg" width="12" height="12" viewBox="0 0 24 24" fill="none"
        stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" className="shrink-0">
        <path d="M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8Z" />
        <path d="M14 2v6h6" />
      </svg>
      <span className="truncate">{name}</span>
    </div>
  );
}

function Composer({ compact, fileName, question, setQuestion, isStreaming, onSubmit, onKeyDown, textareaRef, placeholder }) {
  return (
    <div>
      {fileName && <FileScopeChip name={fileName} />}
      <form
        onSubmit={onSubmit}
        className={`flex items-end gap-2 rounded-3xl border border-slate-200 bg-white shadow-sm transition focus-within:border-indigo-400 focus-within:ring-2 focus-within:ring-indigo-100 dark:border-slate-700 dark:bg-slate-800 dark:focus-within:ring-indigo-900 ${compact ? "px-3 py-2" : "px-4 py-2.5"}`}
      >
        <textarea
          ref={textareaRef}
          rows={1}
          value={question}
          onChange={(e) => setQuestion(e.target.value)}
          onKeyDown={onKeyDown}
          placeholder={placeholder ?? (compact ? "Posez votre question…" : "Ex. : quels sont les signes cliniques de la déshydratation ?")}
          disabled={isStreaming}
          autoFocus={!compact}
          className={`flex-1 resize-none bg-transparent py-1.5 text-sm text-slate-900 outline-none placeholder:text-slate-400 disabled:opacity-60 dark:text-slate-100 ${compact ? "max-h-[120px]" : "max-h-[200px]"}`}
        />
        <button
          type="submit"
          disabled={isStreaming || !question.trim()}
          aria-label="Envoyer la question"
          className="flex h-8 w-8 shrink-0 items-center justify-center rounded-full bg-indigo-600 text-white transition hover:bg-indigo-700 disabled:cursor-not-allowed disabled:bg-slate-200 disabled:text-slate-400 dark:disabled:bg-slate-700"
        >
          <svg xmlns="http://www.w3.org/2000/svg" width="16" height="16" viewBox="0 0 24 24" fill="none"
            stroke="currentColor" strokeWidth="2.5" strokeLinecap="round" strokeLinejoin="round">
            <path d="M12 19V5M5 12l7-7 7 7" />
          </svg>
        </button>
      </form>
    </div>
  );
}
