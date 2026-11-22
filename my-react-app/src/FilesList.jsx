import FileItem from './FileItem.jsx';

// 1234567 -> "1,2 Mo"
const formatSize = (bytes) => {
    if (!bytes) return "";
    const kb = bytes / 1024;
    return kb < 1024 ? `${Math.max(1, Math.round(kb))} Ko` : `${(kb / 1024).toFixed(1).replace(".", ",")} Mo`;
};

const formatDate = (iso) => (iso ? new Date(iso).toLocaleDateString("fr-FR", { day: "numeric", month: "short", year: "numeric" }) : "");

// the document list's rows: the name (FileItem: viewer and download), its size and its date
const FilesList = ({ filesList }) => (
    <>
        {filesList.map((file, index) => (
            <li
                key={file.id ?? `${file.name ?? "file"}-${index}`}
                className="flex items-center justify-between gap-3 rounded-md border border-border bg-card px-4 py-3 shadow-sm">
                <FileItem file={file} />
                <div className="flex shrink-0 items-center gap-2">
                    <span className="rounded-full bg-muted px-2 py-0.5 font-mono text-xs text-muted-foreground">{formatSize(file.size)}</span>
                    <span className="hidden rounded-full bg-muted px-2 py-0.5 font-mono text-xs text-muted-foreground sm:inline">{formatDate(file.createdAt)}</span>
                </div>
            </li>
        ))}
    </>
);

export default FilesList;
