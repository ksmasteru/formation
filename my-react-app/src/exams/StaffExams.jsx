// The trainer's tests (DESIGN.md rule 1): every exam of the formation with its status, and a new
// test from its PDF (the version without answers). The questions are read in the background.
import { useCallback, useEffect, useRef, useState } from "react";
import { Link, useNavigate } from "react-router-dom";
import { ChevronRight, ClipboardCheck, FileUp, LoaderCircle } from "lucide-react";
import Layout from "../Layout";
import { apiClient } from "../apiClient";
import { EmptyState, ErrorBanner, ListSkeleton, PageHeader } from "../components/page";
import { Button } from "@/components/ui/button";
import { Pill } from "../components/exam";
import { STATUS_LABEL, STATUS_TONE, date } from "../lib/exams";
import { plural, serverMessage } from "../lib/format";

export default function StaffExams() {
    const navigate = useNavigate();
    const [exams, setExams] = useState(null);
    const [error, setError] = useState(null);
    const [title, setTitle] = useState("");
    const [file, setFile] = useState(null);
    const [sending, setSending] = useState(false);
    const fileInput = useRef(null);

    const load = useCallback(() => {
        apiClient.get("/api/v1/exams").then((r) => setExams(r.data))
            .catch((e) => setError(serverMessage(e, "Les tests n'ont pas pu être chargés.")));
    }, []);
    useEffect(load, [load]);
    // while a test is being read, the list refreshes
    useEffect(() => {
        if (!exams?.some((e) => e.status === "EXTRACTING")) return undefined;
        const t = setInterval(load, 3000);
        return () => clearInterval(t);
    }, [exams, load]);

    const create = async (ev) => {
        ev.preventDefault();
        setSending(true);
        setError(null);
        const form = new FormData();
        form.append("title", title);
        form.append("file", file);
        try {
            const { data } = await apiClient.post("/api/v1/exams", form);
            navigate(`/tests/${data.id}`);
        } catch (e) {
            setError(serverMessage(e, "Le test n'a pas pu être créé."));
            setSending(false);
        }
    };

    return (
        <Layout active="tests" wide>
            <PageHeader title="Tests" subtitle="Déposez le PDF du sujet (sans les réponses) : l'application en lit les questions, vous les vérifiez, puis vous publiez." />
            <form onSubmit={create} className="mt-6 grid gap-3 rounded-lg border bg-card p-4 sm:grid-cols-[1fr_auto_auto] sm:items-end">
                <label className="text-sm">
                    <span className="text-muted-foreground">Titre</span>
                    <input value={title} onChange={(e) => setTitle(e.target.value)} required maxLength={200} placeholder="Concours blanc n°3"
                        className="mt-1 h-9 w-full rounded-md border bg-background px-3 text-sm outline-none focus-visible:ring-2 focus-visible:ring-ring" />
                </label>
                <div>
                    <input ref={fileInput} type="file" accept="application/pdf" className="sr-only" onChange={(e) => setFile(e.target.files?.[0] ?? null)} />
                    <Button type="button" variant="outline" onClick={() => fileInput.current?.click()} className="w-full max-w-64 justify-start truncate">
                        <FileUp aria-hidden="true" />{file ? file.name : "PDF du sujet"}
                    </Button>
                </div>
                <Button type="submit" disabled={!title.trim() || !file || sending}>
                    {sending && <LoaderCircle className="animate-spin" aria-hidden="true" />}Créer le test
                </Button>
                <p className="text-xs text-muted-foreground sm:col-span-3">Un fichier Word s'exporte en PDF (Fichier › Exporter). Les PDF scannés ne sont pas encore lus.</p>
            </form>

            <div className="mt-6 space-y-2">
                {error && <ErrorBanner message={error} onRetry={load} />}
                {!exams && !error && <ListSkeleton />}
                {exams?.length === 0 && <EmptyState icon={<ClipboardCheck className="size-5" />} title="Aucun test" hint="Créez le premier avec le formulaire ci-dessus." />}
                {exams?.map((e) => (
                    <Link key={e.id} to={`/tests/${e.id}`}
                        className="flex items-center gap-3 rounded-lg border bg-card p-4 outline-none hover:bg-accent focus-visible:ring-2 focus-visible:ring-ring">
                        <div className="min-w-0 flex-1">
                            <p className="truncate font-medium text-foreground">{e.title}</p>
                            <p className="mt-0.5 text-xs text-muted-foreground">
                                {e.questionCount} {plural(e.questionCount, "question")} · créé le {date(e.createdAt)}
                                {e.publishedAt && ` · publié le ${date(e.publishedAt)}`}
                            </p>
                            {e.status === "EXTRACTION_FAILED" && <p className="mt-1 text-xs text-crit">{e.extractionError}</p>}
                        </div>
                        <div className="flex shrink-0 flex-col items-end gap-1">
                            <Pill tone={STATUS_TONE[e.status]}>{e.status === "EXTRACTING" && <LoaderCircle className="size-3 animate-spin" aria-hidden="true" />}{STATUS_LABEL[e.status]}</Pill>
                            {e.status === "PUBLISHED" && <Pill tone={e.keyPublished ? "ok" : "neutral"}>{e.keyPublished ? "Corrigé publié" : "Corrigé à publier"}</Pill>}
                        </div>
                        <ChevronRight className="size-4 shrink-0 text-muted-foreground" aria-hidden="true" />
                    </Link>
                ))}
            </div>
        </Layout>
    );
}
