// A test from photos of its pages (DESIGN.md D-70). While it is COLLECTING, the trainer adds photos,
// a page at a time or several at once, in page order, and removes a bad one; nothing is read until
// "Terminer": the AI then reads the questions from all the photos and proposes each answer, and the
// review screen (ExamEditor) shows the photos next to the cards. The photos are kept on the server:
// the trainer can leave and come back to add the next pages. "Vérifier avec Google" (D-73) does the same
// with Gemini, which proposes the answers from the Google Drive documents, and "Vérifier avec Gemini Neon"
// (D-75) with Gemini's stronger, slower Neon model.
import { useEffect, useRef, useState } from "react";
import { BookOpenCheck, BrainCircuit, Camera, CheckCheck, ImagePlus, Images, LoaderCircle, Trash2 } from "lucide-react";
import { apiClient } from "../apiClient";
import { ErrorBanner } from "../components/page";
import { Button } from "@/components/ui/button";
import { Sheet, SheetContent, SheetDescription, SheetHeader, SheetTitle } from "@/components/ui/sheet";
import { blobUrl, shrinkPhoto } from "../lib/exams";
import { plural, serverMessage } from "../lib/format";

// the server's limit (ExamImageService.MAX_IMAGES)
const MAX_PHOTOS = 20;

// who reads the photos: the same request, the same result, a different route (D-73)
const READERS = {
    ai: {
        path: "finish",
        ask: (photos) => `Terminer avec ${photos} ? L'IA lit ensuite les questions et propose les réponses ; vous les vérifierez avant de publier.`,
    },
    google: {
        path: "verify-google",
        ask: (photos) => `Vérifier avec Google (${photos}) ? Gemini lit ensuite les questions et propose les réponses à partir de vos documents Google Drive ; vous les vérifierez avant de publier.`,
    },
    neon: {
        path: "verify-neon",
        ask: (photos) => `Vérifier avec Gemini Neon (${photos}) ? Gemini Neon, plus fort mais plus lent, lit ensuite les questions et propose les réponses à partir de vos documents Google Drive ; vous les vérifierez avant de publier.`,
    },
};

// one photo, fetched behind the bearer token; version: changes when the pages move up after a removal
function Photo({ path, version, alt, className }) {
    const [url, setUrl] = useState(null);
    useEffect(() => {
        let cancelled = false;
        let made = null;
        blobUrl(path).then((u) => { made = u; if (cancelled) URL.revokeObjectURL(u); else setUrl(u); }).catch(() => setUrl(null));
        return () => { cancelled = true; if (made) URL.revokeObjectURL(made); };
    }, [path, version]);
    if (!url) return <div className={`animate-pulse bg-foreground/[0.06] ${className}`} aria-hidden="true" />;
    return <img src={url} alt={alt} className={className} />;
}

export function PhotoCollector({ exam, onChange }) {
    const [queue, setQueue] = useState(null);   // { done, total } while sending
    const [error, setError] = useState(null);
    const [finishing, setFinishing] = useState(null);   // the reader asked ("ai", "google", "neon") until the reading starts
    const [version, setVersion] = useState(0);
    const camera = useRef(null);
    const gallery = useRef(null);
    const count = exam.images;
    const busy = queue != null || finishing != null;

    // one at a time, in the order chosen: each becomes the next page
    const send = async (files) => {
        const list = [...files].slice(0, Math.max(0, MAX_PHOTOS - count));
        if (list.length < files.length) setError(`Au plus ${MAX_PHOTOS} photos par test : les dernières n'ont pas été ajoutées.`);
        else setError(null);
        if (!list.length) return;
        setQueue({ done: 0, total: list.length });
        try {
            for (let i = 0; i < list.length; i++) {
                const form = new FormData();
                const blob = await shrinkPhoto(list[i]);
                form.append("file", blob, blob === list[i] ? list[i].name : `page-${count + i + 1}.jpg`);
                const { data } = await apiClient.post(`/api/v1/exams/${exam.id}/photos`, form);
                onChange(data);
                setQueue({ done: i + 1, total: list.length });
            }
        } catch (err) {
            setError(serverMessage(err, "La photo n'a pas pu être envoyée."));
        } finally {
            setQueue(null);
        }
    };

    const remove = async (page) => {
        if (!window.confirm(`Retirer la photo de la page ${page} ? Les suivantes remontent d'une page.`)) return;
        setError(null);
        try {
            const { data } = await apiClient.delete(`/api/v1/exams/${exam.id}/photos/${page}`);
            setVersion((v) => v + 1);
            onChange(data);
        } catch (err) {
            setError(serverMessage(err, "La photo n'a pas pu être retirée."));
        }
    };

    const finish = async (reader) => {
        if (!window.confirm(READERS[reader].ask(`${count} ${plural(count, "photo")}`))) return;
        setFinishing(reader);
        setError(null);
        try {
            const { data } = await apiClient.post(`/api/v1/exams/${exam.id}/photos/${READERS[reader].path}`);
            onChange(data);
        } catch (err) {
            setError(serverMessage(err, "La lecture n'a pas pu commencer."));
            setFinishing(null);
        }
    };

    const pick = (e) => { const files = e.target.files ? [...e.target.files] : []; e.target.value = ""; if (files.length) send(files); };

    return (
        <section className="mt-4 space-y-4 rounded-lg border bg-card p-4">
            <div>
                <h2 className="font-semibold text-foreground">Photos du sujet · {count} / {MAX_PHOTOS}</h2>
                <p className="mt-1 text-sm text-muted-foreground">
                    Ajoutez les pages dans l'ordre, une photo par page, bien à plat, nette et en entier. Vous pouvez quitter cette page et revenir :
                    les photos sont gardées. Appuyez sur « Terminer » une fois la dernière page ajoutée.
                </p>
            </div>

            <input ref={camera} type="file" accept="image/*" capture="environment" className="sr-only" onChange={pick} />
            <input ref={gallery} type="file" accept="image/jpeg,image/png,image/webp,image/*" multiple className="sr-only" onChange={pick} />
            <div className="flex flex-wrap items-center gap-2">
                <Button variant="outline" onClick={() => camera.current?.click()} disabled={busy || count >= MAX_PHOTOS}>
                    <Camera aria-hidden="true" />Prendre une photo
                </Button>
                <Button variant="outline" onClick={() => gallery.current?.click()} disabled={busy || count >= MAX_PHOTOS}>
                    <ImagePlus aria-hidden="true" />Choisir des photos
                </Button>
                {queue && (
                    <span className="flex items-center gap-2 text-sm text-muted-foreground" role="status">
                        <LoaderCircle className="size-4 animate-spin" aria-hidden="true" />Envoi {queue.done + 1} / {queue.total}…
                    </span>
                )}
            </div>
            {error && <ErrorBanner message={error} />}

            {count > 0 && (
                <ol className="grid grid-cols-2 gap-3 sm:grid-cols-3 lg:grid-cols-5">
                    {Array.from({ length: count }, (_, i) => i + 1).map((page) => (
                        <li key={`${page}-${version}`} className="overflow-hidden rounded-md border bg-background">
                            <Photo path={`/api/v1/exams/${exam.id}/photos/${page}`} version={version} alt={`Page ${page}`}
                                className="aspect-[3/4] w-full object-cover" />
                            <div className="flex items-center justify-between px-2 py-1">
                                <span className="font-data text-xs text-subtle">Page {page}</span>
                                <Button variant="ghost" size="icon-sm" aria-label={`Retirer la page ${page}`} disabled={busy} onClick={() => remove(page)}><Trash2 /></Button>
                            </div>
                        </li>
                    ))}
                </ol>
            )}

            <div className="flex flex-wrap justify-end gap-2 border-t pt-3">
                <Button variant="outline" onClick={() => finish("neon")} disabled={busy || count === 0}
                    title={count === 0 ? "Ajoutez au moins une photo" : "Gemini Neon, plus fort mais plus lent, lit les photos et propose les réponses à partir de vos documents Google Drive"}>
                    {finishing === "neon" ? <LoaderCircle className="animate-spin" aria-hidden="true" /> : <BrainCircuit aria-hidden="true" />}Vérifier avec Gemini Neon
                </Button>
                <Button variant="outline" onClick={() => finish("google")} disabled={busy || count === 0}
                    title={count === 0 ? "Ajoutez au moins une photo" : "Gemini lit les photos et propose les réponses à partir de vos documents Google Drive"}>
                    {finishing === "google" ? <LoaderCircle className="animate-spin" aria-hidden="true" /> : <BookOpenCheck aria-hidden="true" />}Vérifier avec Google
                </Button>
                <Button onClick={() => finish("ai")} disabled={busy || count === 0} title={count === 0 ? "Ajoutez au moins une photo" : undefined}>
                    {finishing === "ai" ? <LoaderCircle className="animate-spin" aria-hidden="true" /> : <CheckCheck aria-hidden="true" />}Terminer et lire le sujet
                </Button>
            </div>
        </section>
    );
}

// the photos next to the question cards (desktop), or in a sheet (phone)
export function PhotoPages({ id, count }) {
    const [open, setOpen] = useState(false);
    const pages = Array.from({ length: count }, (_, i) => i + 1);
    const list = (
        <ol className="space-y-3">
            {pages.map((page) => (
                <li key={page}>
                    <p className="mb-1 font-data text-xs text-subtle">Page {page}</p>
                    <Photo path={`/api/v1/exams/${id}/photos/${page}`} alt={`Page ${page} du sujet`} className="min-h-40 w-full rounded-md border bg-background" />
                </li>
            ))}
        </ol>
    );
    return (
        <>
            <div className="lg:hidden">
                <Button variant="outline" size="sm" onClick={() => setOpen(true)}><Images aria-hidden="true" />Voir les photos</Button>
                <Sheet open={open} onOpenChange={setOpen}>
                    <SheetContent side="bottom" className="max-h-[90vh] overflow-y-auto font-ui">
                        <SheetHeader>
                            <SheetTitle>Photos du sujet</SheetTitle>
                            <SheetDescription>{count} {plural(count, "page")}, dans l'ordre d'envoi.</SheetDescription>
                        </SheetHeader>
                        <div className="px-4 pb-6">{list}</div>
                    </SheetContent>
                </Sheet>
            </div>
            <div className="sticky top-20 hidden max-h-[calc(100vh-6rem)] overflow-y-auto rounded-lg border bg-foreground/[0.03] p-2 lg:block">{list}</div>
        </>
    );
}
