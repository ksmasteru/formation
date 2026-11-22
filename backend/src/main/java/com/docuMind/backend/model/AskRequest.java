package com.docuMind.backend.model;

// fileId: optional, limits the question to one document; absent, every document is searched.
public record AskRequest(String question, String fileId) {}
