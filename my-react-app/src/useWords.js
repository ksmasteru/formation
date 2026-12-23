// The words of a list's search box, kept in the address (?q=): the header's search (HeaderSearch.jsx) opens a list on
// them, and Back finds them again. The box itself follows a local state: the address is updated a little later, and a
// field that waited for it would lose letters.
import { useState } from "react";
import { useLocation, useNavigationType, useSearchParams } from "react-router-dom";

export function useWords() {
  const [params, setParams] = useSearchParams();
  const { key } = useLocation();
  const type = useNavigationType();
  const inAddress = params.get("q") ?? "";
  const [words, setWords] = useState(inAddress);
  const [seen, setSeen] = useState(key);

  // arrived from elsewhere (a link, Back), not from typing here: the box takes the address's words
  if (key !== seen) {
    setSeen(key);
    if (type !== "REPLACE") setWords(inAddress);
  }

  const change = (next) => {
    setWords(next);
    setParams(next ? { q: next } : {}, { replace: true });
  };
  return [words, change];
}
