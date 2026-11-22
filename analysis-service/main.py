# analysis-service/main.py
# The Python side service. Only the backend calls it, over the compose network
# (AnalysisServiceClient). It is a skeleton for now: it will parse DOCX QCM files later.
from fastapi import FastAPI

app = FastAPI(title="Analysis service")


@app.get("/health")
def health():
    return {"status": "ok"}
