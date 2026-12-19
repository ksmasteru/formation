// The "Importer des tests" tab (DESIGN.md rule 1, D-65): only for bringing questions in. A new test from
// one file, a PDF or a Word file (D-53), ideally in the standard format with its RÉPONSES section (D-48),
// in a branch and, for the questions the file doesn't label, a theme: every question lands in the
// question bank in its branch and theme. Or from photos of the pages (D-70): the test is created, then
// its page sends the photos until "Terminer"; the AI reads them and proposes the answers. From here too: the bank, and a test generated from it. The
// tests themselves (drafts to check, published ones) are in the "Tests" tab.
import { useRef, useState } from "react";
import { Link, useNavigate } from "react-router-dom";
import { Camera, Database, FileText, FileUp, LoaderCircle, Shuffle } from "lucide-react";
import Layout from "../Layout";
import { apiClient } from "../apiClient";
import { ErrorBanner, PageHeader } from "../components/page";
import { Button } from "@/components/ui/button";
import { BranchThemeFields } from "../components/themes";
import { useThemes } from "../lib/themes";
import { serverMessage } from "../lib/format";

export default function StaffExams() {
    const navigate = useNavigate();
    const { themes } = useThemes();
    const [error, setError] = useState(null);
    const [title, setTitle] = useState("");
    const [branch, setBranch] = useState("COMMUN");
    const [theme, setTheme] = useState("");
    const [file, setFile] = useState(null);
    // "file": a PDF or a Word file; "photos": photos of the pages, sent on the test's page (D-70)
    const [source, setSource] = useState("file");
    const [sending, setSending] = useState(false);
    const pdfInput = useRef(null);
    const wordInput = useRef(null);

    const create = async (ev) => {
        ev.preventDefault();
        setSending(true);
        setError(null);
        if (source === "photos") {
            try {
                const { data } = await apiClient.post("/api/v1/exams/photos", { title: title.trim(), branch, theme: theme.trim() || null });
                navigate(`/tests/${data.id}`);
            } catch (e) {
                setError(serverMessage(e, "Le test n'a pas pu être créé."));
                setSending(false);
            }
            return;
        }
        const form = new FormData();
        form.append("title", title.trim());
        form.append("branch", branch);
        if (theme.trim()) form.append("theme", theme.trim());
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
            <PageHeader title="Importer des tests"
                subtitle="Un test en PDF ou en Word avec sa section RÉPONSES, ou des photos de ses pages : chaque question rejoint la banque de questions, dans sa branche et son thème. Vous la vérifiez ensuite avant de publier." />
            <form onSubmit={create} className="mt-6 space-y-4 rounded-lg border bg-card p-4">
                <div className="inline-flex rounded-md border p-0.5 text-sm" role="group" aria-label="Source du test">
                    {[["file", "Fichier PDF ou Word", FileText], ["photos", "Photos du sujet", Camera]].map(([value, label, Icon]) => (
                        <button key={value} type="button" aria-pressed={source === value} onClick={() => { setSource(value); setError(null); }}
                            className={`flex items-center gap-1.5 rounded px-3 py-1 outline-none focus-visible:ring-2 focus-visible:ring-ring ${source === value ? "bg-primary text-primary-foreground" : "text-muted-foreground hover:text-foreground"}`}>
                            <Icon className="size-4" aria-hidden="true" />{label}
                        </button>
                    ))}
                </div>
                <label className="block text-sm">
                    <span className="text-muted-foreground">Titre</span>
                    <input value={title} onChange={(e) => setTitle(e.target.value)} required maxLength={200} placeholder="Concours blanc n°3"
                        className="mt-1 h-9 w-full rounded-md border bg-background px-3 text-sm outline-none focus-visible:ring-2 focus-visible:ring-ring" />
                </label>
                <div>
                    <BranchThemeFields branch={branch} onBranch={setBranch} theme={theme} onTheme={setTheme} themes={themes} />
                    <p className="mt-1.5 text-xs text-muted-foreground">
                        Les questions prennent le thème de leur ligne « Thème : … » ou de leur titre « Bloc … » dans le fichier ; le thème ci-dessus (facultatif)
                        sert pour celles qui n'en ont pas. Chaque question se reclasse ensuite sur la page du test.
                    </p>
                </div>
                {source === "photos" ? (
                    <div className="space-y-3">
                        <p className="text-sm text-muted-foreground">
                            Créez le test, puis ajoutez les photos des pages dans l'ordre (appareil photo ou galerie), autant de fois que nécessaire,
                            et appuyez sur « Terminer ». L'IA lit alors les questions et propose une réponse à chacune, avec son explication :
                            vous vérifiez chaque question et chaque réponse avant de publier.
                        </p>
                        <div className="flex justify-end">
                            <Button type="submit" disabled={!title.trim() || sending}>
                                {sending ? <LoaderCircle className="animate-spin" aria-hidden="true" /> : <Camera aria-hidden="true" />}Créer et ajouter les photos
                            </Button>
                        </div>
                        {error && <ErrorBanner message={error} />}
                    </div>
                ) : (<>
                <div className="flex flex-wrap items-center gap-2">
                    <input ref={pdfInput} type="file" accept={PDF_TYPES} className="sr-only" onChange={(e) => { setFile(e.target.files?.[0] ?? null); e.target.value = ""; }} />
                    <input ref={wordInput} type="file" accept={WORD_TYPES} className="sr-only" onChange={(e) => { setFile(e.target.files?.[0] ?? null); e.target.value = ""; }} />
                    <Button type="button" variant="outline" onClick={() => pdfInput.current?.click()}><FileUp aria-hidden="true" />Importer un PDF</Button>
                    <Button type="button" variant="outline" onClick={() => wordInput.current?.click()}><FileText aria-hidden="true" />Importer un Word</Button>
                    <span className="text-sm text-muted-foreground">{file ? <>Fichier : <span className="font-medium text-foreground">{file.name}</span></> : "Aucun fichier choisi"}</span>
                    <Button type="submit" className="ml-auto" disabled={!title.trim() || !file || sending}>
                        {sending && <LoaderCircle className="animate-spin" aria-hidden="true" />}Créer le test
                    </Button>
                </div>
                <p className="text-xs text-muted-foreground">Word : un fichier .docx (un ancien .doc s'enregistre en .docx depuis Word). Les PDF scannés ne sont pas encore lus.</p>
                {error && <ErrorBanner message={error} />}
                <FormatHelp />
                </>)}
            </form>

            {/* what the bank allows: see its questions by theme, and make a test from them */}
            <div className="mt-6 grid gap-3 sm:grid-cols-2">
                <Link to="/tests/banque" className="flex items-start gap-3 rounded-lg border bg-card p-4 outline-none hover:bg-accent focus-visible:ring-2 focus-visible:ring-ring">
                    <Database className="mt-0.5 size-5 text-primary" aria-hidden="true" />
                    <span>
                        <span className="block font-medium text-foreground">Banque de questions</span>
                        <span className="mt-0.5 block text-sm text-muted-foreground">Toutes vos questions, par branche et par thème, avec leurs réponses.</span>
                    </span>
                </Link>
                <Link to="/tests/generer" className="flex items-start gap-3 rounded-lg border bg-card p-4 outline-none hover:bg-accent focus-visible:ring-2 focus-visible:ring-ring">
                    <Shuffle className="mt-0.5 size-5 text-primary" aria-hidden="true" />
                    <span>
                        <span className="block font-medium text-foreground">Générer un test</span>
                        <span className="mt-0.5 block text-sm text-muted-foreground">Des questions tirées au hasard dans les thèmes de votre choix, prêtes à publier.</span>
                    </span>
                </Link>
            </div>
            <p className="mt-4 text-sm text-muted-foreground">Vos tests (à vérifier, publiés) sont dans l'onglet <Link to="/resultats" className="text-primary hover:underline">Tests</Link>.</p>
        </Layout>
    );
}

// the file pickers' filters (the server checks the file itself)
const PDF_TYPES = ".pdf,application/pdf";
const WORD_TYPES = ".docx,application/vnd.openxmlformats-officedocument.wordprocessingml.document";

// the standard format (DESIGN D-48): read instantly by the app; any other layout is read by the AI
const SAMPLE = `Thème : Cardiologie
1- La fréquence cardiaque normale de l'adulte au repos est :
a) 40 à 50 par minute
b) 60 à 100 par minute
c) 110 à 130 par minute

Cas clinique (questions 2 et 3) : Monsieur B., 58 ans, diabétique…
2- Cette situation évoque :
a) une hyperglycémie
b) une hypoglycémie
…

RÉPONSES
1 : b
2 : b
3 : a, c
4 : annulée`;

function FormatHelp() {
    return (
        <details className="text-xs text-muted-foreground sm:col-span-3">
            <summary className="cursor-pointer font-medium text-foreground">Le format conseillé (lu instantanément, sans erreur de recopie)</summary>
            <div className="mt-2 grid gap-3 md:grid-cols-[minmax(0,1fr)_minmax(0,1fr)]">
                <pre className="overflow-x-auto rounded-md bg-foreground/[0.04] p-3 font-data text-[11px] leading-relaxed text-foreground">{SAMPLE}</pre>
                <ul className="list-disc space-y-1 pl-4">
                    <li>Chaque question commence par son numéro et un tiret : <code>1-</code> (ou <code>1.</code>). Dans Word, la numérotation automatique convient.</li>
                    <li>Les options suivent, une par ligne : <code>a)</code> à <code>f)</code>, de 2 à 6 par question.</li>
                    <li>Un cas partagé : <code>Cas clinique (questions 2 et 3) :</code> ou <code>(questions 2 à 4)</code>.</li>
                    <li>Facultatif : <code>Thème : …</code> (ou un titre <code>Bloc I — …</code>, <code>Partie 2 : …</code>) avant les questions d'un même thème, pour le tableau de bord.</li>
                    <li>À la fin, un titre <code>RÉPONSES</code> seul sur sa ligne, puis une ligne par question : <code>2 : a, c</code> pour plusieurs réponses, <code>4 : annulée</code> pour annuler.</li>
                    <li>Pas de colonnes. Dans un PDF, pas de tableau non plus ; dans un Word, la section RÉPONSES peut être un tableau à deux colonnes (n°, réponses). Un fichier dans un autre format est lu par l'IA : vérifiez-le avec d'autant plus de soin.</li>
                </ul>
            </div>
        </details>
    );
}
