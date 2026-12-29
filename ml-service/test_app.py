import train  # noqa: F401  (writes model.joblib)
from fastapi.testclient import TestClient
from app import app

client = TestClient(app)


def score(**changes):
    body = {"amount": 100, "transfers_last_minute": 1, "new_payee": False, "hour": 14} | changes
    return client.post("/score", json=body).json()["probability"]


def test_riskier_behaviour_scores_higher():
    assert score(amount=80_000, transfers_last_minute=6, new_payee=True, hour=2) > score()


def test_bad_input_is_rejected():
    assert client.post("/score", json={"amount": -1}).status_code == 422
