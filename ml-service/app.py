import joblib
from fastapi import FastAPI
from pydantic import BaseModel, Field
from model import VERSION

bundle = joblib.load("model.joblib")
app = FastAPI()


class Features(BaseModel):
    amount: float = Field(gt=0)
    transfers_last_minute: int = Field(ge=0)
    new_payee: bool
    hour: int = Field(ge=0, le=23)


@app.post("/score")
def score(f: Features):
    row = [[f.amount, f.transfers_last_minute, int(f.new_payee), f.hour]]
    p = float(bundle["model"].predict_proba(row)[0, 1])
    return {"probability": p, "flagged": p >= bundle["metrics"]["threshold"], "model_version": VERSION}


@app.get("/metrics")
def metrics():
    return bundle["metrics"]
