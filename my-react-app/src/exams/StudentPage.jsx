// One student for the trainer (DESIGN.md D-58): every published test with its status and score; a sent
// test opens the student's copy next to the key (ReportPage), which comes back here.
//
//   ← GET /api/v1/students/{id}/results   { name, email, published, submitted, graded, averagePercent,
//                                           exams: [{ examId, title, status, score, total, submittedAt, gradedAt }] }
import { useCallback, useEffect, useState } from "react";
import { Link, useParams } from "react-router-dom";
import { ChevronRight } from "lucide-react";
import Layout from "../Layout";
import { apiClient } from "../apiClient";
import { BackLink, ErrorBanner, ListSkeleton, PageHeader } from "../components/page";
import { Pill, Score, StatTile } from "../components/exam";
import DeskTable, { TwoLines } from "../components/DeskTable";
import { DESK, useMinWidth } from "../useMinWidth";
import { dateTime } from "../lib/exams";
import { serverMessage } from "../lib/format";

// a copy opens once the student has sent it (D-57)
const STATUS = { GRADED: ["ok", "Corrigé"], SUBMITTED: ["primary", "Envoyé, à corriger"], IN_PROGRESS: ["warn", "En cours"], NOT_STARTED: ["neutral", "Non commencé"] };
const SENT = ["SUBMITTED", "GRADED"];

const sentLine = (e) => (e.submittedAt ? `Envoyé le ${dateTime(e.submittedAt)}` : e.status === "IN_PROGRESS" ? "Ses réponses seront visibles une fois envoyées" : "Pas encore commencé");

const COLUMNS = [
    { key: "title", label: "Test", width: "minmax(0,2fr)", cell: (e) => <TwoLines strong main={e.title} sub={sentLine(e)} /> },
    { key: "status", label: "État", width: "minmax(0,1fr)", cell: (e) => <Pill tone={STATUS[e.status][0]}>{STATUS[e.status][1]}</Pill> },
    { key: "score", label: "Note", width: "9rem", end: true, cell: (e) => (e.status === "GRADED" ? <Score score={e.score} total={e.total} /> : "—") },
];

export default function StudentPage() {
    const { id } = useParams();
    const desk = useMinWidth(DESK);
    const [student, setStudent] = useState(null);
    const [error, setError] = useState(null);

    const load = useCallback(() => {
        apiClient.get(`/api/v1/students/${id}/results`).then((r) => { setError(null); setStudent(r.data); })
            .catch((e) => setError(serverMessage(e, "Cet étudiant n'a pas pu être chargé.")));
    }, [id]);
    useEffect(load, [load]);

    return (
        <Layout active="students">
            <BackLink to="/etudiants">Étudiants</BackLink>
            {error && <div className="mt-4"><ErrorBanner message={error} onRetry={load} /></div>}
            {!student && !error && <div className="mt-4"><ListSkeleton /></div>}
            {student && (
                <>
                    <PageHeader page="students" title={student.name} subtitle={student.email} />
                    <div className="mt-5 grid grid-cols-3 gap-2 sm:max-w-xl">
                        <StatTile label="Tests envoyés" value={`${student.submitted}/${student.published}`} />
                        <StatTile label="Corrigés" value={student.graded} />
                        <StatTile label="Moyenne" value={student.averagePercent == null ? "—" : `${Math.round(student.averagePercent)} %`} />
                    </div>

                    <section className="mt-8">
                        <h2 className="text-sm font-semibold text-foreground">Ses tests</h2>
                        {desk && <DeskTable className="mt-2" label="Ses tests" columns={COLUMNS} rows={student.exams} keyOf={(e) => e.examId} empty="Aucun test publié pour l'instant."
                            to={(e) => (SENT.includes(e.status) ? `/resultats/${e.examId}/${id}` : null)}
                            state={() => ({ from: { to: `/etudiants/${id}`, label: student.name } })} />}
                        {!desk && <ul className="mt-2 divide-y rounded-lg border bg-card">
                            {student.exams.map((e) => {
                                const [tone, label] = STATUS[e.status];
                                const content = (
                                    <>
                                        {/* on a phone the status goes under the name, which would be cut beside it */}
                                        <div className="flex min-w-0 flex-1 flex-col items-start gap-1.5 sm:flex-row sm:items-center sm:gap-3">
                                            <div className="min-w-0 sm:flex-1">
                                                <p className="[overflow-wrap:anywhere] text-sm font-medium text-foreground">{e.title}</p>
                                                <p className="text-xs text-muted-foreground">{sentLine(e)}</p>
                                            </div>
                                            <Pill tone={tone}>{label}</Pill>
                                        </div>
                                        <span className="shrink-0 text-right sm:w-24">{e.status === "GRADED" && <Score score={e.score} total={e.total} />}</span>
                                        <ChevronRight className={`size-4 shrink-0 ${SENT.includes(e.status) ? "text-muted-foreground" : "invisible"}`} aria-hidden="true" />
                                    </>
                                );
                                return (
                                    <li key={e.examId}>
                                        {SENT.includes(e.status)
                                            ? <Link to={`/resultats/${e.examId}/${id}`} state={{ from: { to: `/etudiants/${id}`, label: student.name } }}
                                                className="flex items-center gap-3 px-4 py-3 hover:bg-accent">{content}</Link>
                                            : <div className="flex items-center gap-3 px-4 py-3">{content}</div>}
                                    </li>
                                );
                            })}
                            {student.exams.length === 0 && <li className="px-4 py-6 text-center text-sm text-muted-foreground">Aucun test publié pour l'instant.</li>}
                        </ul>}
                    </section>
                </>
            )}
        </Layout>
    );
}
