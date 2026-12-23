// One test in the "Tests" tab (DESIGN.md rule 8, D-45, D-59): its stats, the students who sent their
// copy (each one opens it next to the key), the others folded away, the CSV, and where the students
// went wrong, question by question.
import { useCallback, useEffect, useState } from "react";
import { Link, useParams } from "react-router-dom";
import { ChevronRight, Download, Pencil } from "lucide-react";
import Layout from "../Layout";
import { apiClient } from "../apiClient";
import { BackLink, ErrorBanner, ListSkeleton, PageHeader } from "../components/page";
import DeskTable, { TwoLines } from "../components/DeskTable";
import { DESK, useMinWidth } from "../useMinWidth";
import { Button } from "@/components/ui/button";
import { Pill, RateBars, Score, StatTile } from "../components/exam";
import { dateTime, download, rate } from "../lib/exams";
import { plural, serverMessage } from "../lib/format";

// a copy opens once the student has sent it (D-57): until then it is theirs
const STATUS = { GRADED: ["ok", "Corrigé"], SUBMITTED: ["primary", "Envoyé"], IN_PROGRESS: ["warn", "En cours"], NOT_STARTED: ["neutral", "Non commencé"] };
const SENT = ["SUBMITTED", "GRADED"];

const COLUMNS = [
    { key: "name", label: "Étudiant", width: "minmax(0,2fr)", cell: (r) => <TwoLines strong main={r.name} sub={r.email} /> },
    { key: "sent", label: "Envoyé le", width: "minmax(0,1fr)", cell: (r) => (r.submittedAt ? dateTime(r.submittedAt) : "—") },
    { key: "status", label: "État", width: "8rem", cell: (r) => <Pill tone={STATUS[r.status][0]}>{STATUS[r.status][1]}</Pill> },
    { key: "score", label: "Note", width: "9rem", end: true, cell: (r) => (r.status === "GRADED" ? <Score score={r.score} total={r.total} /> : "—") },
];

export default function ExamResults() {
    const { id } = useParams();
    const desk = useMinWidth(DESK);
    const [results, setResults] = useState(null);
    const [analytics, setAnalytics] = useState(null);
    const [error, setError] = useState(null);
    const load = useCallback(() => {
        Promise.all([apiClient.get(`/api/v1/exams/${id}/results`), apiClient.get(`/api/v1/exams/${id}/analytics`)])
            .then(([r, a]) => { setError(null); setResults(r.data); setAnalytics(a.data); })
            .catch((e) => setError(serverMessage(e, "Les résultats n'ont pas pu être chargés.")));
    }, [id]);
    useEffect(load, [load]);

    const sent = results?.rows.filter((r) => SENT.includes(r.status)) ?? [];
    const notSent = results?.rows.filter((r) => !SENT.includes(r.status)) ?? [];
    const inProgress = notSent.filter((r) => r.status === "IN_PROGRESS").length;

    return (
        <Layout active="results">
            <BackLink to="/resultats">Tests</BackLink>
            {error && <div className="mt-4"><ErrorBanner message={error} onRetry={load} /></div>}
            {!results && !error && <div className="mt-4"><ListSkeleton /></div>}
            {results && analytics && (
                <>
                    <PageHeader page="results" title={results.title}
                        subtitle={results.keyPublished ? "Les copies de vos étudiants et les questions les plus ratées." : "Les copies seront corrigées à la publication des résultats (date à choisir sur la page du test)."}>
                        <Button asChild variant="outline" size="sm"><Link to={`/tests/${id}`}><Pencil aria-hidden="true" />Questions et corrigé</Link></Button>
                        <Button variant="outline" size="sm" onClick={() => download(`/api/v1/exams/${id}/results.csv`, "resultats.csv")}>
                            <Download aria-hidden="true" />Exporter (Excel)
                        </Button>
                    </PageHeader>
                    <div className="mt-5 grid grid-cols-2 gap-2 sm:grid-cols-4">
                        <StatTile label="Copies envoyées" value={`${sent.length}/${results.students}`} hint={`${plural(results.students, "étudiant")} dans la formation`} />
                        <StatTile label="Corrigées" value={results.graded} hint={results.submitted ? `${results.submitted} en attente du corrigé` : null} />
                        <StatTile label="Moyenne" value={results.averagePercent == null ? "—" : `${Math.round(results.averagePercent)} %`} />
                        <StatTile label="Question la plus ratée" value={analytics.questions[0]?.wrongRate == null ? "—" : `n° ${analytics.questions[0].no}`}
                            hint={analytics.questions[0]?.wrongRate == null ? null : `${rate(analytics.questions[0].wrongRate)} d'erreurs`} />
                    </div>

                    {/* the students who sent their copy: each one opens it */}
                    <section className="mt-8">
                        <h2 className="text-sm font-semibold text-foreground">Copies envoyées · {sent.length}</h2>
                        {desk && <DeskTable className="mt-2" label="Copies envoyées" columns={COLUMNS} rows={sent} keyOf={(r) => r.studentId}
                            to={(r) => `/resultats/${id}/${r.studentId}`} empty="Aucune copie envoyée pour l'instant." />}
                        {!desk && <ul className="mt-2 divide-y rounded-lg border bg-card">
                            {sent.map((r) => (
                                <li key={r.studentId}>
                                    <Link to={`/resultats/${id}/${r.studentId}`} className="flex items-center gap-3 px-4 py-3 hover:bg-accent">
                                        <StudentRow r={r} />
                                        <ChevronRight className="size-4 shrink-0 text-muted-foreground" aria-hidden="true" />
                                    </Link>
                                </li>
                            ))}
                            {sent.length === 0 && <li className="px-4 py-6 text-center text-sm text-muted-foreground">Aucune copie envoyée pour l'instant.</li>}
                        </ul>}
                    </section>

                    {/* the others: their answers stay theirs until they send them (D-57) */}
                    {notSent.length > 0 && (
                        <details className="mt-4 rounded-lg border bg-card">
                            <summary className="cursor-pointer px-4 py-3 text-sm text-muted-foreground">
                                {notSent.length} {plural(notSent.length, "étudiant")} sans copie envoyée
                                {inProgress > 0 && ` (${inProgress} en cours)`}
                            </summary>
                            <ul className="divide-y border-t">
                                {notSent.map((r) => (
                                    <li key={r.studentId} className="flex items-center gap-3 px-4 py-3"
                                        title={r.status === "IN_PROGRESS" ? "Visible une fois la copie envoyée" : undefined}>
                                        <StudentRow r={r} />
                                        <ChevronRight className="invisible size-4 shrink-0" aria-hidden="true" />
                                    </li>
                                ))}
                            </ul>
                        </details>
                    )}

                    <QuestionAnalytics analytics={analytics} />
                </>
            )}
        </Layout>
    );
}

// a student's line: name, e-mail and when the copy was sent, status, score
function StudentRow({ r }) {
    const [tone, label] = STATUS[r.status];
    return (
        <>
            {/* on a phone the status goes under the name, which would be cut beside it */}
            <div className="flex min-w-0 flex-1 flex-col items-start gap-1.5 sm:flex-row sm:items-center sm:gap-3">
                <div className="min-w-0 max-w-full sm:flex-1">
                    <p className="[overflow-wrap:anywhere] text-sm font-medium text-foreground">{r.name}</p>
                    <p className="text-xs text-muted-foreground [overflow-wrap:anywhere]">{r.email}{r.submittedAt && ` · envoyé le ${dateTime(r.submittedAt)}`}</p>
                </div>
                <Pill tone={tone}>{label}</Pill>
            </div>
            <span className="shrink-0 text-right sm:w-24">{r.status === "GRADED" && <Score score={r.score} total={r.total} />}</span>
        </>
    );
}

// per question, worst first: % of the graded students who got it wrong (blank counts as wrong), the
// most chosen wrong answer, and each option's share
export function QuestionAnalytics({ analytics }) {
    const rated = analytics.questions.filter((q) => q.wrongRate != null);
    if (analytics.graded === 0)
        return <p className="mt-8 rounded-md border border-dashed px-4 py-6 text-center text-sm text-muted-foreground">Les statistiques apparaîtront après les premières copies corrigées.</p>;
    return (
        <>
            {analytics.topics.length > 0 && (
                <section className="mt-8">
                    <h2 className="text-sm font-semibold text-foreground">Par thème</h2>
                    <p className="mt-0.5 text-xs text-muted-foreground">Part des réponses fausses ou vides, sur les copies corrigées.</p>
                    <div className="mt-3 max-w-4xl rounded-lg border bg-card p-4">
                        <RateBars rows={analytics.topics.map((t) => ({ key: t.topic, label: t.topic, value: t.wrongRate,
                            sub: `${t.questions} ${plural(t.questions, "question")} · ${t.answers} ${plural(t.answers, "réponse")}`,
                            detail: `${t.wrong} ${plural(t.wrong, "réponse fausse ou vide", "réponses fausses ou vides")} sur ${t.answers}` }))}
                            valueLabel={(r) => rate(r.value)} />
                    </div>
                </section>
            )}
            <section className="mt-8">
                <h2 className="text-sm font-semibold text-foreground">Question par question</h2>
                <p className="mt-0.5 text-xs text-muted-foreground">Sur {analytics.graded} {plural(analytics.graded, "copie corrigée", "copies corrigées")}, les plus ratées d'abord. La pratique n'est jamais comptée.</p>
                <ol className="mt-3 grid grid-cols-1 gap-3 xl:grid-cols-2">
                    {rated.map((q) => (
                        <li key={q.no} className="rounded-lg border bg-card p-4">
                            <div className="flex items-start justify-between gap-3">
                                <p className="text-sm text-foreground"><span className="font-data text-xs text-subtle">Q{q.no}{q.topic && ` · ${q.topic}`}</span><br />{q.stem}</p>
                                <p className="shrink-0 text-right">
                                    <span className="block font-data text-lg font-semibold text-foreground">{rate(q.wrongRate)}</span>
                                    <span className="text-xs text-muted-foreground">d'erreurs</span>
                                </p>
                            </div>
                            <p className="mt-1 text-xs text-muted-foreground">
                                {q.wrong + q.blank} {plural(q.wrong + q.blank, "étudiant")} sur {q.graded} · bonne réponse {q.correct}
                                {q.topWrongAnswer && ` · réponse fausse la plus fréquente : ${q.topWrongAnswer} (${q.topWrongCount})`}
                                {q.blank > 0 && ` · ${q.blank} sans réponse`}
                            </p>
                            <div className="mt-3">
                                <RateBars rows={Object.entries(q.choices).map(([l, n]) => ({ key: l, value: q.graded ? n / q.graded : 0,
                                    label: <>{l}{q.correct?.includes(l) && <span className="ml-2 text-xs font-medium text-ok">✓ bonne réponse</span>}</>,
                                    detail: `${n} ${plural(n, "étudiant")} ${plural(n, "a", "ont")} coché ${l}` }))}
                                    valueLabel={(r) => rate(r.value)} />
                            </div>
                        </li>
                    ))}
                </ol>
            </section>
        </>
    );
}
