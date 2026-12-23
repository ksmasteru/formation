// The formation's course documents (the Documents tab, every member): the whole list on opening,
// filtered by name as one types. Each document opens in the viewer or downloads (FileItem.jsx).
//
//   list ← GET /api/v1/files?q=…   { files: [{ id, name, size, contentType, kind, createdAt }], filesCount }
import { useEffect, useRef, useState } from "react";
import { FileSearch } from "lucide-react";
import { EmptyState, ErrorBanner, ListSkeleton, PageHeader } from "@/components/page";
import { Count, FilterFrame, SearchField } from "@/components/filters";
import { plural } from "@/lib/format";
import { apiClient } from "./apiClient";
import Layout from "./Layout";
import FilesList from "./FilesList.jsx";
import { useWords } from "./useWords";

const DEBOUNCE_MS = 300;

export default function SearchPage() {
  const [query, setQuery] = useWords();
  const [attempt, setAttempt] = useState(0); // bumped by Réessayer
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
  }, [query, attempt]);

  const files = results?.files ?? [];

  return (
    <Layout active="search">
      <PageHeader page="search" title="Documents" subtitle="Les documents de cours de la formation, à lire ou à télécharger." />
      <div className="mt-6 space-y-3">
        <FilterFrame><SearchField label="Chercher un document" placeholder="Titre du document" value={query} onChange={setQuery} /></FilterFrame>
        {status === "loading" && results === null && <ListSkeleton />}
        {status === "error" && <ErrorBanner message="Les documents n'ont pas pu être chargés." onRetry={() => setAttempt((n) => n + 1)} />}
        {results !== null && status !== "error" && files.length === 0 && (query.trim()
          ? <Count>Aucun document ne correspond à « {query.trim()} ».</Count>
          : <EmptyState icon={<FileSearch className="size-5" aria-hidden="true" />} title="Aucun document" hint="Les documents de cours de la formation apparaîtront ici." />)}
        {files.length > 0 && status !== "error" && (
          <>
            <Count>{files.length} {plural(files.length, "document")}</Count>
            <FilesList filesList={files} />
          </>
        )}
      </div>
    </Layout>
  );
}
