// The report after "Me corriger" (DESIGN.md rule 4, D-43): the score, then every question with the
// student's choices and the correct ones; "Mes erreurs" keeps the wrong and blank ones. Three uses:
// the student's submission (/examens/:id/rapport), a practice attempt
// (/entrainement/:examId/:attemptId/rapport), and a student's answers for the trainer
// (/resultats/:id/:studentId). The student downloads their own as a PDF (D-67).
import { useCallback, useEffect, useState } from "react";
import { Link, useLocation, useNavigate, useParams } from "react-router-dom";
import { ArrowLeft, Download, Dumbbell, LoaderCircle } from "lucide-react";
import Layout from "../Layout";
import { apiClient } from "../apiClient";
import { ErrorBanner, ListSkeleton } from "../components/page";
import { Button } from "@/components/ui/button";
import { PdfButton, ReportView } from "../components/exam";
import { dateTime, download } from "../lib/exams";
import { serverMessage } from "../lib/format";

export default function ReportPage({ kind = "submission" }) {
    const location = useLocation();
    const params = useParams();
    const examId = kind === "practice" ? params.examId : params.id;
    const navigate = useNavigate();
    const [report, setReport] = useState(null);
    const [exam, setExam] = useState(null);
    const [error, setError] = useState(null);
    const [starting, setStarting] = useState(false);
    const [saving, setSaving] = useState(false);
    const [pdfError, setPdfError] = useState(null);

    const path = {
        submission: `/api/v1/exams/${examId}/submission/report`,
        practice: `/api/v1/practice/${params.attemptId}/report`,
        staff: `/api/v1/exams/${examId}/results/${params.studentId}`,
    }[kind];

    const load = useCallback(() => {
        Promise.all([apiClient.get(path), apiClient.get(`/api/v1/exams/${examId}`)])
            .then(([r, e]) => { setError(null); setReport(r.data); setExam(e.data); })
            .catch((err) => setError(serverMessage(err, "Le rapport n'a pas pu être chargé.")));
    }, [path, examId]);
    useEffect(load, [load]);

    // after a session on my mistakes (D-68), carry on with those still wrong; else the whole test
    const onMistakes = kind === "practice" && Boolean(report?.attempt?.questionNos);
    const practise = async () => {
        setStarting(true);
        try {
            const { data } = await apiClient.post(`/api/v1/exams/${examId}/practice${onMistakes ? "/mistakes" : ""}`);
            navigate(`/entrainement/${examId}/${data.id}`);
        } catch (err) {
            setError(serverMessage(err, "L'entraînement n'a pas pu commencer."));
            setStarting(false);
        }
    };

    const savePdf = async () => {
        setSaving(true);
        setPdfError(null);
        try {
            await download(`${path}.pdf`, `Rapport - ${report.title}.pdf`);
        } catch (err) {
            setPdfError(serverMessage(err, "Le PDF n'a pas pu être créé."));
        } finally {
            setSaving(false);
        }
    };

    // a copy opened from a student's page (the Students tab) goes back there
    const from = location.state?.from;
    const back = kind === "staff" && from ? from
        : kind === "staff" ? { to: `/resultats/${examId}`, label: "Le test" }
        : kind === "practice" ? { to: "/entrainement", label: "Entraînement" } : { to: "/entrainement", label: "Entraînement" };
    const graded = report?.attempt?.status === "GRADED";
    return (
        <Layout active={kind === "staff" ? (from ? "students" : "results") : kind === "practice" ? "practice" : "exams"}>
            <Link to={back.to} className="inline-flex items-center gap-1 text-sm text-muted-foreground hover:text-foreground">
                <ArrowLeft className="size-4" aria-hidden="true" />{back.label}
            </Link>
            {error && <div className="mt-4"><ErrorBanner message={error} onRetry={load} /></div>}
            {!report && !error && <div className="mt-4"><ListSkeleton /></div>}
            {report && (
                <>
                    <header className="mt-3">
                        <p className="text-xs font-medium uppercase tracking-wide text-primary">
                            {kind === "practice" ? (onMistakes ? "Entraînement corrigé · mes erreurs" : "Entraînement corrigé")
                                : kind === "staff" ? "Copie de l'étudiant" : "Examen corrigé"}
                        </p>
                        <h1 className="mt-1 text-xl font-semibold tracking-tight text-foreground">{report.title}</h1>
                        <p className="mt-1 text-sm text-muted-foreground">
                            {graded ? `Corrigé le ${dateTime(report.attempt.gradedAt)}`
                                : `Envoyée le ${dateTime(report.attempt.submittedAt)} · corrigée dès la publication du corrigé.`}
                        </p>
                    </header>
                    <div className="mt-5">
                        <ReportView report={report} actions={
                            <>
                                {kind !== "staff" && (
                                    <Button size="sm" onClick={practise} disabled={starting}>
                                        <Dumbbell aria-hidden="true" />
                                        {kind !== "practice" ? "S'entraîner sur ce test" : onMistakes ? "Continuer sur mes erreurs" : "Recommencer"}
                                    </Button>
                                )}
                                {kind !== "staff" && graded && (
                                    <Button size="sm" variant="outline" onClick={savePdf} disabled={saving}>
                                        {saving ? <LoaderCircle className="animate-spin" aria-hidden="true" /> : <Download aria-hidden="true" />}
                                        Télécharger en PDF
                                    </Button>
                                )}
                                {pdfError && <p role="alert" className="basis-full text-sm text-crit">{pdfError}</p>}
                                {/* students never get the test's PDFs (DESIGN D-51): the report shows them the key */}
                                {kind === "staff" && <PdfButton path={`/api/v1/exams/${examId}/test-pdf`} title={report.title} label="Sujet" />}
                                {kind === "staff" && exam?.hasAnswerPdf && (
                                    <PdfButton path={`/api/v1/exams/${examId}/answer-pdf`} title={`${report.title} : corrigé`} label="Corrigé (PDF)" />
                                )}
                            </>
                        } />
                    </div>
                </>
            )}
        </Layout>
    );
}
