// The document list: the name opens the viewer, the button downloads (FileItem.jsx). Size and date beside them, as a
// table's columns on a computer.
import FileItem from "./FileItem.jsx";

// 1234567 -> "1,2 Mo"
const formatSize = (bytes) => {
    if (!bytes) return "—";
    const kb = bytes / 1024;
    return kb < 1024 ? `${Math.max(1, Math.round(kb))} Ko` : `${(kb / 1024).toFixed(1).replace(".", ",")} Mo`;
};

const formatDate = (iso) => (iso ? new Date(iso).toLocaleDateString("fr-FR", { day: "numeric", month: "short", year: "numeric" }) : "—");

const FilesList = ({ filesList }) => (
    <ul className="divide-y divide-border rounded-md border border-border bg-card">
        {filesList.map((file, index) => (
            <FileItem key={file.id ?? `${file.name ?? "file"}-${index}`} file={file} size={formatSize(file.size)} date={formatDate(file.createdAt)} />
        ))}
    </ul>
);

export default FilesList;
