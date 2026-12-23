// The "Importer" tab (OWNER, ASSISTANT): a course document for the Documents tab and the assistant's answers.
//
//   upload → POST /api/v1/files/upload   multipart: file, title
import { useRef, useState } from "react";
import { FileUp, LoaderCircle } from "lucide-react";
import { cn } from "@/lib/utils";
import { Button } from "@/components/ui/button";
import { ErrorBanner, PageHeader } from "@/components/page";
import { apiClient } from "./apiClient";
import Layout from "./Layout";
import { done } from "./done";

export default function UploadPage() {
  const [file, setFile] = useState(null);
  const [title, setTitle] = useState("");
  const [isDragging, setIsDragging] = useState(false);
  const [progress, setProgress] = useState(null); // null: not sending
  const [error, setError] = useState(null);
  const input = useRef(null);

  function pickFile(selected) {
    if (!selected) return;
    setFile(selected);
    setError(null);
    // the title field keeps what the user typed; an empty one gets the file name
    setTitle((current) => current || selected.name.replace(/\.[^/.]+$/, ""));
  }

  async function submit(event) {
    event.preventDefault();
    if (!file) return;
    setProgress(0);
    setError(null);
    const form = new FormData();
    form.append("file", file);
    form.append("title", title);
    try {
      // no Content-Type header here: the browser sets it, with the multipart boundary the server needs
      await apiClient.post("/api/v1/files/upload", form, {
        onUploadProgress: (e) => { if (e.total) setProgress(Math.round((e.loaded / e.total) * 100)); },
      });
      done(`« ${title} » est envoyé`, { description: "Il apparaît dans Documents, et l'assistant pourra s'en servir dans un instant." });
      setFile(null);
      setTitle("");
      if (input.current) input.current.value = "";
    } catch (err) {
      setError(err.response?.status === 403 ? "Vous n'avez pas le droit d'ajouter des documents dans cette formation."
        : err.response?.status === 413 ? "Ce fichier est trop lourd : 20 Mo au maximum."
        : "L'envoi a échoué. Vérifiez le fichier et votre connexion, puis réessayez.");
    } finally {
      setProgress(null);
    }
  }

  const sending = progress !== null;
  return (
    <Layout active="upload">
      <PageHeader page="upload" title="Importer un document" subtitle="Les étudiants le verront dans Documents, et l'assistant répondra à partir de son contenu." />
      <form onSubmit={submit} className="mt-6 max-w-2xl space-y-4 rounded-md border border-border bg-card p-4 sm:p-6">
        <button type="button" onClick={() => input.current?.click()}
          onDragOver={(e) => { e.preventDefault(); setIsDragging(true); }} onDragLeave={() => setIsDragging(false)}
          onDrop={(e) => { e.preventDefault(); setIsDragging(false); pickFile(e.dataTransfer.files?.[0]); }}
          className={cn("flex w-full flex-col items-center justify-center rounded-md border-2 border-dashed px-4 py-10 text-center outline-none transition-colors focus-visible:ring-2 focus-visible:ring-ring",
            isDragging ? "border-primary bg-primary/10" : "border-input hover:border-primary")}>
          <FileUp className="size-6 text-primary" aria-hidden="true" />
          <span className="mt-2 max-w-full break-words text-sm font-medium text-foreground">{file ? file.name : "Déposez un fichier ici, ou cliquez pour le choisir"}</span>
          <span className="mt-1 text-xs text-muted-foreground">{file ? "Cliquez pour en choisir un autre" : "PDF, texte ou markdown, 20 Mo au maximum"}</span>
        </button>
        <input ref={input} type="file" className="hidden" accept=".pdf,.txt,.md,application/pdf,text/plain,text/markdown" onChange={(e) => pickFile(e.target.files?.[0])} />

        <label className="block text-sm font-medium text-foreground">Titre
          <input type="text" required value={title} onChange={(e) => setTitle(e.target.value)}
            className="mt-1.5 h-10 w-full rounded-md border border-input bg-background px-3 text-sm font-normal outline-none focus-visible:border-ring focus-visible:ring-2 focus-visible:ring-ring/30" />
        </label>

        {sending && (
          <div role="progressbar" aria-label="Envoi du document" aria-valuenow={progress} aria-valuemin={0} aria-valuemax={100}>
            <div className="h-1.5 w-full overflow-hidden rounded-full bg-muted"><div className="h-full bg-primary transition-all" style={{ width: `${progress}%` }} /></div>
            <p className="mt-1 font-data text-xs text-muted-foreground">{progress} %</p>
          </div>
        )}
        {error && <ErrorBanner message={error} />}
        <Button type="submit" size="lg" className="w-full" disabled={!file || !title.trim() || sending}>
          {sending && <LoaderCircle className="animate-spin" aria-hidden="true" />}{sending ? "Envoi…" : "Envoyer le document"}
        </Button>
      </form>
    </Layout>
  );
}
