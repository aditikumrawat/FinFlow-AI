import json
import joblib
from model import train

model, metrics = train()
joblib.dump({"model": model, "metrics": metrics}, "model.joblib")
print(json.dumps(metrics, indent=2))
