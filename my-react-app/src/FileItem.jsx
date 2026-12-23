// A document of the list: its name opens it (a PDF or a text, in the app), the button downloads it.
import { useEffect, useState } from "react";
import { Download, FileText, LoaderCircle, X } from "lucide-react";
import { toast } from "sonner";
import { Button } from "@/components/ui/button";
import { Sheet, SheetClose, SheetContent, SheetTitle } from "@/components/ui/sheet";
import { apiClient } from "./apiClient";
import { download } from "./lib/exams";

export default function FileItem({ file, size, date }) {
  const [downloading, setDownloading] = useState(false);
  const [open, setOpen] = useState(false);
  const path = `/api/v1/files/id/${encodeURIComponent(file.id)}`;

  const save = async () => {
    setDownloading(true);
    try {
      await download(path, file.name);
    } catch {
      toast.error("Le document n'a pas pu être téléchargé.", { description: "Vérifiez votre connexion et réessayez." });
    } finally {
      setDownloading(false);
    }
  };

  const saveButton = (
    <Button variant="outline" size="sm" onClick={save} disabled={downloading} aria-label={`Télécharger ${file.name}`}>
      {downloading ? <LoaderCircle className="animate-spin" aria-hidden="true" /> : <Download aria-hidden="true" />}<span className="max-sm:hidden">Télécharger</span>
    </Button>
  );

  return (
    <li className="relative flex items-center gap-3 px-4 py-3 transition-colors hover:bg-accent/50">
      <FileText className="size-5 shrink-0 text-muted-foreground" aria-hidden="true" />
      <div className="min-w-0 flex-1">
        <button type="button" onClick={() => setOpen(true)}
          className="block max-w-full text-left text-sm font-medium text-foreground outline-none after:absolute after:inset-0 focus-visible:after:ring-2 focus-visible:after:ring-inset focus-visible:after:ring-ring">
          <span className="block [overflow-wrap:anywhere]">{file.name}</span>
        </button>
        <p className="mt-0.5 text-xs text-muted-foreground lg:hidden">{size} · {date}</p>
      </div>
      <span className="hidden w-20 text-right font-data text-xs text-muted-foreground lg:block">{size}</span>
      <span className="hidden w-28 text-sm text-muted-foreground lg:block">{date}</span>
      <span className="relative z-[1]">{saveButton}</span>

      <Sheet open={open} onOpenChange={setOpen}>
        <SheetContent side="bottom" showCloseButton={false} aria-describedby={undefined} className="h-[94dvh] gap-0 rounded-t-lg p-0 font-ui">
          <div className="flex items-center gap-2 border-b border-border px-4 py-2">
            <SheetTitle className="min-w-0 flex-1 truncate text-sm">{file.name}</SheetTitle>
            {saveButton}
            <SheetClose aria-label="Fermer" className="flex size-10 items-center justify-center rounded-sm text-muted-foreground outline-none hover:bg-accent focus-visible:ring-2 focus-visible:ring-ring">
              <X className="size-5" aria-hidden="true" />
            </SheetClose>
          </div>
          <div className="min-h-0 flex-1 overflow-auto bg-background p-2"><Preview path={path} name={file.name} /></div>
        </SheetContent>
      </Sheet>
    </li>
  );
}

// the document itself: a PDF in the browser's viewer, a text as it is; anything else can only be downloaded
function Preview({ path, name }) {
  const [shown, setShown] = useState({ kind: "loading" });

  useEffect(() => {
    let cancelled = false;
    let url = null;
    apiClient.get(`${path}?inline=true`, { responseType: "blob" })
      .then(async ({ data, headers }) => {
        const type = headers["content-type"] || "application/octet-stream";
        if (type.includes("pdf")) {
          url = URL.createObjectURL(new Blob([data], { type }));
          if (cancelled) URL.revokeObjectURL(url);
          else setShown({ kind: "pdf", url });
        } else if (type.startsWith("text/") || type.includes("md")) {
          const text = await data.text();
          if (!cancelled) setShown({ kind: "text", text });
        } else if (!cancelled) setShown({ kind: "other" });
      })
      .catch(() => { if (!cancelled) setShown({ kind: "error" }); });
    return () => {
      cancelled = true;
      if (url) URL.revokeObjectURL(url);
    };
  }, [path]);

  if (shown.kind === "pdf") return <iframe src={shown.url} title={name} className="h-full w-full rounded-sm" />;
  if (shown.kind === "text") return <pre className="mx-auto max-w-4xl whitespace-pre-wrap break-words p-3 font-ui text-sm text-foreground">{shown.text}</pre>;
  return (
    <p className="flex h-full items-center justify-center gap-2 px-6 text-center text-sm text-muted-foreground">
      {shown.kind === "loading" ? <><LoaderCircle className="size-4 animate-spin" aria-hidden="true" />Chargement de l'aperçu…</>
        : shown.kind === "error" ? "L'aperçu de ce fichier n'a pas pu être chargé : téléchargez-le."
        : "Ce type de fichier ne peut pas être affiché ici : téléchargez-le."}
    </p>
  );
}
