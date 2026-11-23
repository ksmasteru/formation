// Which pages each role sees (UserRole on the backend, docs/DESIGN.md §2). The links show in this
// order, and the first one is where the app opens after login.
//
// For most roles this only hides links: a hidden page can still be opened by its URL, so the
// backend has to refuse what a role may not do. Students (LOCKED_ROLES) are also kept to their own
// pages: App.jsx's ProtectedRoute sends any other URL back to their home page.
import { Building2, ClipboardCheck, ClipboardList, Dumbbell, FileSearch, FileUp, LayoutDashboard, MessageSquareText, TrendingUp, Users } from "lucide-react";

// each role's name, as shown to people
export const ROLE_LABEL = {
  SUPER_ADMIN: "Administrateur",
  OWNER: "Formateur",
  ASSISTANT: "Assistant",
  STUDENT: "Étudiant",
};

// keyed by the `active` value each page passes to <Layout>
// soon: shown in the sidebar as a coming page, not a link
export const NAV_LINKS = {
  search:      { to: "/documents",    label: "Documents",       icon: FileSearch },
  upload:      { to: "/upload",       label: "Importer",        icon: FileUp },
  ask:         { to: "/ask",          label: "Assistant",       icon: MessageSquareText },
  members:     { to: "/members",      label: "Membres",         icon: Users },
  formations:  { to: "/formations",   label: "Formations",      icon: Building2 },
  // the students' exam tabs (DESIGN.md rule 12)
  exams:       { to: "/examens",      label: "Examens",         icon: ClipboardList },
  practice:    { to: "/entrainement", label: "Entraînement",    icon: Dumbbell },
  progress:    { to: "/progression",  label: "Ma progression",  icon: TrendingUp },
  // the trainer's exams and dashboard
  dashboard:   { to: "/tableau-de-bord", label: "Tableau de bord", icon: LayoutDashboard },
  tests:       { to: "/tests",        label: "Tests",           icon: ClipboardCheck },
};

export const ROLE_TABS = {
  // the platform owner works on the formations only, never inside one
  SUPER_ADMIN: ["formations"],
  OWNER: ["dashboard", "tests", "members", "search", "upload", "ask"],
  ASSISTANT: ["dashboard", "tests", "search", "upload", "ask"],
  // students take the exams, practise, follow their progress, read the documents and ask about them
  STUDENT: ["exams", "practice", "progress", "search", "ask"],
};

// the roles that get the intranet's sidebar; the others keep the top bar
export const SIDEBAR_ROLES = ["OWNER", "ASSISTANT"];

// how the sidebar groups a role's links; a link outside every section is left out
export const NAV_SECTIONS = [
  { title: "Examens",        pages: ["dashboard", "tests"] },
  { title: "Formation",      pages: ["members"] },
  { title: "Documents",      pages: ["search", "ask", "upload"] },
];

// an unknown role gets the student's links, the smallest set
export const tabsFor = (role) => ROLE_TABS[role] ?? ROLE_TABS.STUDENT;

// roles that may only open their own pages (an old bookmark to /documents goes home instead)
export const LOCKED_ROLES = ["STUDENT"];

// whether `role` may be on `path`: one of its links, or a page under one ("/forms/…").
// "Mon compte" (/compte) is everyone's: it has no link in the tabs, only the header's icon.
// /bienvenue is where a student chooses a password after a login link
export const canOpen = (role, path) =>
  !LOCKED_ROLES.includes(role) || path === "/compte" || path === "/bienvenue" ||
  tabsFor(role).some((page) => {
    const to = NAV_LINKS[page].to;
    return to && (path === to || path.startsWith(`${to}/`));
  });

export const homeFor = (role) => NAV_LINKS[tabsFor(role).find((page) => NAV_LINKS[page].to)].to;
