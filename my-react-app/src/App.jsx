// App.jsx
import { BrowserRouter, Routes, Route, Navigate, useLocation } from "react-router-dom";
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
import { canOpen, homeFor } from "./roleTabs";
import { pdfjs} from "react-pdf";

pdfjs.GlobalWorkerOptions.workerSrc =
  new URL("pdfjs-dist/build/pdf.worker.min.js", import.meta.url).toString();
  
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
          <Route path="*" element={<HomeRedirect />} />
        </Routes>
      </BrowserRouter>
    </AuthProvider>
    </ThemeProvider>
  );
}