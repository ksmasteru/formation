// The formation's course documents (the Documents tab, every member): the whole list on opening,
// filtered by name as one types. Each document opens in the viewer or downloads (FileItem.jsx).
//
//   list ← GET /api/v1/files?q=…   { files: [{ id, name, size, contentType, kind, createdAt }], filesCount }
import { useEffect, useRef, useState } from "react";
import { apiClient } from "./apiClient";
import Layout from "./Layout";
import FilesList from "./FilesList.jsx";

const DEBOUNCE_MS = 300;

export default function SearchPage() {
  const [query, setQuery] = useState("");
  const [results, setResults] = useState(null); // null until the first answer
  const [status, setStatus] = useState("loading"); // loading | success | error
  const abortControllerRef = useRef(null);

  useEffect(() => {
    const trimmed = query.trim();
    // the first load is immediate; later keystrokes wait a little, so typing doesn't send a request each
    const timeoutId = setTimeout(() => {
      // a newer search cancels the one still in flight, so an old answer never overwrites a fresher one
      abortControllerRef.current?.abort();
      const controller = new AbortController();
      abortControllerRef.current = controller;
      setStatus("loading");
      apiClient
        .get("/api/v1/files", { params: trimmed ? { q: trimmed } : {}, signal: controller.signal })
        .then(({ data }) => {
          setResults(data);
          setStatus("success");
        })
        .catch((err) => {
          if (err.code === "ERR_CANCELED") return;
          setStatus("error");
        });
    }, results === null ? 0 : DEBOUNCE_MS);
    return () => clearTimeout(timeoutId);
    // results is only read to know whether this is the first load
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [query]);

  const files = results?.files ?? [];

  return (
    <Layout active="search">
      <h1 className="text-xl font-semibold text-foreground">Documents</h1>
      <p className="mt-1 text-sm text-muted-foreground">Les documents de cours de la formation.</p>

      <input
        type="search"
        value={query}
        onChange={(e) => setQuery(e.target.value)}
        placeholder="Rechercher par titre…"
        aria-label="Rechercher un document"
        className="mt-4 w-full rounded-md border border-input bg-background px-4 py-2.5 text-sm text-foreground shadow-sm outline-none transition placeholder:text-subtle focus-visible:border-ring focus-visible:ring-2 focus-visible:ring-ring/30"
      />

      <div className="mt-6">
        {status === "loading" && results === null && (
          <ul className="space-y-2" role="status" aria-label="Chargement">
            {[0, 1, 2].map((i) => (
              <li key={i} className="h-16 animate-pulse rounded-md bg-card" />
            ))}
          </ul>
        )}

        {status === "error" && (
          <p role="alert" className="rounded-md border border-crit/30 bg-crit/10 px-3 py-2 text-sm text-crit">
            Les documents n'ont pas pu être chargés. Réessayez.
          </p>
        )}

        {results !== null && status !== "error" && files.length === 0 && (
          <p className="text-sm text-muted-foreground">
            {query.trim() ? `Aucun document ne correspond à « ${query.trim()} ».` : "Aucun document pour l'instant."}
          </p>
        )}

        {files.length > 0 && status !== "error" && (
          <ul className="space-y-2">
            <FilesList filesList={files} />
          </ul>
        )}
      </div>
    </Layout>
  );
}
