// Which pages each role sees (UserRole on the backend, docs/DESIGN.md §2). The links show in this
// order, and the first one is where the app opens after login.
//
// For most roles this only hides links: a hidden page can still be opened by its URL, so the
// backend has to refuse what a role may not do. Students (LOCKED_ROLES) are also kept to their own
// pages: App.jsx's ProtectedRoute sends any other URL back to their home page.
import { BookOpen, Building2, ClipboardCheck, ClipboardList, ClipboardPlus, Dumbbell, FileSearch, FileUp, GraduationCap, LayoutDashboard, Megaphone, MessageSquareText, TrendingUp, Users } from "lucide-react";

// each role's name, as shown to people
export const ROLE_LABEL = {
  SUPER_ADMIN: "Administrateur",
  OWNER: "Formateur",
  ASSISTANT: "Assistant",
  STUDENT: "Étudiant",
};

// keyed by the `active` value each page passes to <Layout>
// short: the name in the phone's bar, when the full one doesn't fit in its pill (PhoneNav.jsx)
export const NAV_LINKS = {
  // the courses to download, by branch and theme (D-61)
  courses:     { to: "/cours",        label: "Cours",           icon: BookOpen },
  search:      { to: "/documents",    label: "Documents",       icon: FileSearch },
  upload:      { to: "/upload",       label: "Importer",        icon: FileUp },
  ask:         { to: "/ask",          label: "Assistant",       icon: MessageSquareText },
  members:     { to: "/members",      label: "Membres",         icon: Users },
  // messages to the whole formation (D-63); students reach the page from the notifications
  announcements: { to: "/annonces",   label: "Annonces",        icon: Megaphone },
  formations:  { to: "/formations",   label: "Formations",      icon: Building2 },
  // the students' exam tabs (DESIGN.md rule 12)
  exams:       { to: "/examens",      label: "Examens",         icon: ClipboardList },
  practice:    { to: "/entrainement", label: "Entraînement",    icon: Dumbbell },
  progress:    { to: "/progression",  label: "Ma progression",  icon: TrendingUp },
  // the trainer's exams and dashboard
  dashboard:   { to: "/tableau-de-bord", label: "Tableau de bord", icon: LayoutDashboard },
  // the tests sent by the students: pick one, its stats, then each student's copy
  results:     { to: "/resultats",    label: "Tests",           icon: ClipboardCheck },
  // uploading a test and its answers, checking them, publishing
  tests:       { to: "/tests",        label: "Importer des tests", short: "Importer tests", icon: ClipboardPlus },
  // each student's tests and answers (D-58)
  students:    { to: "/etudiants",    label: "Étudiants",       icon: GraduationCap },
};

// ordered by use: a phone shows the first four, then « Plus » (all five of a student's)
export const ROLE_TABS = {
  // the platform owner works on the formations only, never inside one
  SUPER_ADMIN: ["formations"],
  OWNER: ["dashboard", "results", "students", "tests", "announcements", "members", "courses", "search", "upload", "ask"],
  ASSISTANT: ["dashboard", "results", "students", "tests", "announcements", "courses", "search", "upload", "ask"],
  // students take the exams, practise, follow their progress and read the documents; the assistant
  // (ask) is staff only (DESIGN D-55, refused by the backend too)
  STUDENT: ["exams", "practice", "progress", "courses", "search"],
};

// how the left menu groups a role's links; a link outside every section is left out
export const NAV_SECTIONS = [
  { title: "Examens",        pages: ["dashboard", "results", "students", "tests", "exams", "practice", "progress"] },
  { title: "Formation",      pages: ["announcements", "members", "formations"] },
  { title: "Documents",      pages: ["courses", "search", "ask", "upload"] },
];

// an unknown role gets the student's links, the smallest set
export const tabsFor = (role) => ROLE_TABS[role] ?? ROLE_TABS.STUDENT;

// roles that may only open their own pages (an old bookmark to /documents goes home instead)
export const LOCKED_ROLES = ["STUDENT"];

// whether `role` may be on `path`: one of its links, or a page under one ("/forms/…").
// "Mon compte" (/compte) is everyone's: it has no link in the tabs, only the header's icon. So is
// "Annonces" (/annonces): students reach it from the notifications, their phone bar being full.
// /bienvenue is where a student chooses a password after a login link
export const canOpen = (role, path) =>
  !LOCKED_ROLES.includes(role) || path === "/compte" || path === "/bienvenue" || path === "/annonces" ||
  tabsFor(role).some((page) => {
    const to = NAV_LINKS[page].to;
    return to && (path === to || path.startsWith(`${to}/`));
  });

export const homeFor = (role) => NAV_LINKS[tabsFor(role).find((page) => NAV_LINKS[page].to)].to;
