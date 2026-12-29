"""Synthetic training data and the model. Metrics describe this generator, not real fraud."""
import numpy as np
from lightgbm import LGBMClassifier
from sklearn.metrics import average_precision_score, precision_recall_curve, precision_score, recall_score

FEATURES = ["amount", "transfers_last_minute", "new_payee", "hour"]
VERSION = "lgbm-synthetic-1"


def generate(n=200_000, seed=7):
    r = np.random.default_rng(seed)
    amount = r.lognormal(7, 1.6, n)
    velocity = 1 + r.poisson(0.4, n)
    new_payee = r.binomial(1, 0.15, n)
    hour = r.integers(0, 24, n)
    logit = -7.5 + 1.1 * np.log1p(amount / 5000) + 0.9 * (velocity - 1) + 1.4 * new_payee + 1.2 * (hour < 5)
    y = r.binomial(1, 1 / (1 + np.exp(-logit)))
    return np.column_stack([amount, velocity, new_payee, hour]), y


def train():
    x, y = generate()  # row order stands in for time: train on the past, test on the newest
    a, b = int(len(y) * 0.6), int(len(y) * 0.8)
    model = LGBMClassifier(n_estimators=100, num_leaves=15, learning_rate=0.03, min_child_samples=200, verbose=-1)
    model.fit(x[:a], y[:a])
    p, r, t = precision_recall_curve(y[a:b], model.predict_proba(x[a:b])[:, 1])
    threshold = float(t[np.argmax(2 * p[:-1] * r[:-1] / (p[:-1] + r[:-1] + 1e-9))])
    test = model.predict_proba(x[b:])[:, 1]
    metrics = {
        "fraud_rate": float(y[b:].mean()),
        "pr_auc": float(average_precision_score(y[b:], test)),
        "precision": float(precision_score(y[b:], test >= threshold)),
        "recall": float(recall_score(y[b:], test >= threshold)),
        "threshold": threshold,
    }
    return model, metrics
