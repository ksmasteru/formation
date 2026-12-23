// App.jsx
import { BrowserRouter, Routes, Route, Navigate, useLocation, useParams } from "react-router-dom";
import { AuthProvider, useAuth } from "./AuthContext";
import LoginPage from "./LoginPage";
import SearchPage from "./SearchPage";
import Formations from "./Formations";
import UploadPage from "./UploadPage";
import { ThemeProvider } from "./ThemeContext";
import Ask from "./Ask";
import LinkLogin from "./LinkLogin";
import FirstPassword from "./FirstPassword";
import Account from "./Account";
import Members from "./Members";
import MemberProfile from "./MemberProfile";
import StudentExams from "./exams/StudentExams";
import AttemptPage from "./exams/AttemptPage";
import ReportPage from "./exams/ReportPage";
import PracticePage from "./exams/PracticePage";
import ProgressPage from "./exams/ProgressPage";
import StaffExams from "./exams/StaffExams";
import ExamEditor from "./exams/ExamEditor";
import ExamResults from "./exams/ExamResults";
import Dashboard from "./exams/Dashboard";
import Students from "./exams/Students";
import StudentPage from "./exams/StudentPage";
import ReviewTests from "./exams/ReviewTests";
import QuestionBank from "./exams/QuestionBank";
import GenerateTest from "./exams/GenerateTest";
import Courses from "./Courses";
import Announcements from "./Announcements";
import ConnectionStatus from "./ConnectionStatus";
import { Toaster } from "@/components/ui/sonner";
import { canOpen, homeFor } from "./roleTabs";
import { pdfjs} from "react-pdf";

// The worker must be the exact pdf.js version react-pdf is built on (else pdf.js refuses it: "API
// version does not match the Worker version"), so package.json pins pdfjs-dist to react-pdf's own
// pdfjs-dist version; bump both together. Vite copies the file into the build's assets.
pdfjs.GlobalWorkerOptions.workerSrc =
  new URL("pdfjs-dist/build/pdf.worker.min.mjs", import.meta.url).toString();

// /tests/:id/resultats(/:studentId), the results' address before the "Tests" tab: same page, new place
function OldResults() {
  const { id, studentId } = useParams();
  return <Navigate to={`/resultats/${id}${studentId ? `/${studentId}` : ""}`} replace />;
}

function ProtectedRoute({ children }) {
  const { user, isAuthenticated, isLoading } = useAuth();
  const { pathname } = useLocation();
  if (isLoading) return null; // or a spinner
  if (!isAuthenticated) return <Navigate to="/login" replace />;
  // signed in with a login link: a password first (the backend refuses everything else meanwhile)
  if (user.mustChangePassword && pathname !== "/bienvenue") return <Navigate to="/bienvenue" replace />;
  // a locked role on a page that isn't theirs (old bookmark, reopened tab) goes back home
  if (!canOpen(user.role, pathname)) return <Navigate to={homeFor(user.role)} replace />;
  return children;
}

// an unknown URL (or "/") goes to the signed-in role's first page
function HomeRedirect() {
  const { user, isLoading } = useAuth();
  if (isLoading) return null;
  return <Navigate to={user ? homeFor(user.role) : "/login"} replace />;
}

export default function App() {
  return (
  <ThemeProvider>
  <AuthProvider>
      <BrowserRouter>
        <Routes>
          <Route path="/formations" element={<ProtectedRoute><Formations /></ProtectedRoute>} />
          <Route path="/login" element={<LoginPage />} />
          {/* an owner's login link: signs a student in without a password */}
          <Route path="/t/:token" element={<LinkLogin />} />
          <Route path="/bienvenue" element={<ProtectedRoute><FirstPassword /></ProtectedRoute>} />
          <Route path="/documents" element={<ProtectedRoute><SearchPage /></ProtectedRoute>} />
          <Route path="/upload" element={<ProtectedRoute><UploadPage /></ProtectedRoute>} />
          <Route path="/ask" element={<ProtectedRoute><Ask /></ProtectedRoute>}/>
          <Route path="/compte" element={<ProtectedRoute><Account/></ProtectedRoute>}/>
          <Route path="/members" element={<ProtectedRoute><Members/></ProtectedRoute>}/>
          <Route path="/members/:id" element={<ProtectedRoute><MemberProfile/></ProtectedRoute>}/>
          {/* students: exams, practice, progress (DESIGN.md rule 12) */}
          <Route path="/examens" element={<ProtectedRoute><StudentExams /></ProtectedRoute>} />
          <Route path="/examens/:id" element={<ProtectedRoute><AttemptPage /></ProtectedRoute>} />
          <Route path="/examens/:id/rapport" element={<ProtectedRoute><ReportPage kind="submission" /></ProtectedRoute>} />
          <Route path="/entrainement" element={<ProtectedRoute><PracticePage /></ProtectedRoute>} />
          <Route path="/entrainement/:examId/:attemptId" element={<ProtectedRoute><AttemptPage practice /></ProtectedRoute>} />
          <Route path="/entrainement/:examId/:attemptId/rapport" element={<ProtectedRoute><ReportPage kind="practice" /></ProtectedRoute>} />
          <Route path="/progression" element={<ProtectedRoute><ProgressPage /></ProtectedRoute>} />
          {/* trainer and assistants: tests, results, dashboard */}
          <Route path="/tableau-de-bord" element={<ProtectedRoute><Dashboard /></ProtectedRoute>} />
          <Route path="/tests" element={<ProtectedRoute><StaffExams /></ProtectedRoute>} />
          {/* the question bank and a test generated from it (D-65); before /tests/:id */}
          <Route path="/tests/banque" element={<ProtectedRoute><QuestionBank /></ProtectedRoute>} />
          <Route path="/tests/generer" element={<ProtectedRoute><GenerateTest /></ProtectedRoute>} />
          <Route path="/tests/:id" element={<ProtectedRoute><ExamEditor /></ProtectedRoute>} />
          {/* the "Tests" tab: the tests sent by the students, then each one's copy */}
          <Route path="/resultats" element={<ProtectedRoute><ReviewTests /></ProtectedRoute>} />
          <Route path="/resultats/:id" element={<ProtectedRoute><ExamResults /></ProtectedRoute>} />
          <Route path="/resultats/:id/:studentId" element={<ProtectedRoute><ReportPage kind="staff" /></ProtectedRoute>} />
          {/* the old addresses of those pages */}
          <Route path="/tests/:id/resultats" element={<OldResults />} />
          <Route path="/tests/:id/resultats/:studentId" element={<OldResults />} />
          <Route path="/cours" element={<ProtectedRoute><Courses /></ProtectedRoute>} />
          <Route path="/annonces" element={<ProtectedRoute><Announcements /></ProtectedRoute>} />
          <Route path="/etudiants" element={<ProtectedRoute><Students /></ProtectedRoute>} />
          <Route path="/etudiants/:id" element={<ProtectedRoute><StudentPage /></ProtectedRoute>} />
          <Route path="*" element={<HomeRedirect />} />
        </Routes>
        <ConnectionStatus />
        {/* « done » messages, for every page (done.js), above the phone's bar and a page's row of actions; both offsets: a
            wider screen's, and a phone's */}
        <Toaster position="bottom-right" visibleToasts={4} containerAriaLabel="Messages"
          offset={{ bottom: "var(--float-bottom)", right: "1.5rem" }}
          mobileOffset={{ bottom: "var(--float-bottom)", left: "0.75rem", right: "0.75rem" }} />
      </BrowserRouter>
    </AuthProvider>
    </ThemeProvider>
  );
}
