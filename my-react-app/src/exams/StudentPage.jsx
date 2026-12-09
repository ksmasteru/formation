// One student for the trainer (DESIGN.md D-58): every published test with its status and score; a sent
// test opens the student's copy next to the key (ReportPage), which comes back here.
//
//   ← GET /api/v1/students/{id}/results   { name, email, published, submitted, graded, averagePercent,
//                                           exams: [{ examId, title, status, score, total, submittedAt, gradedAt }] }
import { useCallback, useEffect, useState } from "react";
import { Link, useParams } from "react-router-dom";
import { ArrowLeft, ChevronRight } from "lucide-react";
import Layout from "../Layout";
import { apiClient } from "../apiClient";
import { ErrorBanner, ListSkeleton } from "../components/page";
import { Pill, Score, StatTile } from "../components/exam";
import { dateTime } from "../lib/exams";
import { serverMessage } from "../lib/format";

// a copy opens once the student has sent it (D-57)
const STATUS = { GRADED: ["ok", "Corrigé"], SUBMITTED: ["primary", "Envoyé, à corriger"], IN_PROGRESS: ["warn", "En cours"], NOT_STARTED: ["neutral", "Non commencé"] };
const SENT = ["SUBMITTED", "GRADED"];

export default function StudentPage() {
    const { id } = useParams();
    const [student, setStudent] = useState(null);
    const [error, setError] = useState(null);

    const load = useCallback(() => {
        apiClient.get(`/api/v1/students/${id}/results`).then((r) => { setError(null); setStudent(r.data); })
            .catch((e) => setError(serverMessage(e, "Cet étudiant n'a pas pu être chargé.")));
    }, [id]);
    useEffect(load, [load]);

    return (
        <Layout active="students" wide>
            <Link to="/etudiants" className="inline-flex items-center gap-1 text-sm text-muted-foreground hover:text-foreground">
                <ArrowLeft className="size-4" aria-hidden="true" />Étudiants
            </Link>
            {error && <div className="mt-4"><ErrorBanner message={error} onRetry={load} /></div>}
            {!student && !error && <div className="mt-4"><ListSkeleton /></div>}
            {student && (
                <>
                    <header className="mt-3">
                        <h1 className="text-xl font-semibold tracking-tight text-foreground">{student.name}</h1>
                        <p className="mt-1 text-sm text-muted-foreground">{student.email}</p>
                    </header>
                    <div className="mt-5 grid grid-cols-3 gap-2 sm:max-w-xl">
                        <StatTile label="Tests envoyés" value={`${student.submitted}/${student.published}`} />
                        <StatTile label="Corrigés" value={student.graded} />
                        <StatTile label="Moyenne" value={student.averagePercent == null ? "—" : `${Math.round(student.averagePercent)} %`} />
                    </div>

                    <section className="mt-8">
                        <h2 className="text-sm font-semibold text-foreground">Ses tests</h2>
                        <ul className="mt-2 divide-y rounded-lg border bg-card">
                            {student.exams.map((e) => {
                                const [tone, label] = STATUS[e.status];
                                const content = (
                                    <>
                                        <div className="min-w-0 flex-1">
                                            <p className="truncate text-sm font-medium text-foreground">{e.title}</p>
                                            <p className="truncate text-xs text-muted-foreground">
                                                {e.submittedAt ? `Envoyé le ${dateTime(e.submittedAt)}` : e.status === "IN_PROGRESS" ? "Ses réponses seront visibles une fois envoyées" : "Pas encore commencé"}
                                            </p>
                                        </div>
                                        <Pill tone={tone}>{label}</Pill>
                                        <span className="w-24 text-right">{e.status === "GRADED" && <Score score={e.score} total={e.total} />}</span>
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
                        </ul>
                    </section>
                </>
            )}
        </Layout>
    );
}
