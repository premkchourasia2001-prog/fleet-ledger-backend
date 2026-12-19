import cv2
import numpy as np
from fastapi import FastAPI, File, UploadFile
from rapidocr_onnxruntime import RapidOCR

app = FastAPI()
engine = RapidOCR()

@app.post("/ocr")
async def ocr_image(file: UploadFile = File(...)):
    raw = await file.read()
    arr = np.frombuffer(raw, np.uint8)
    img = cv2.imdecode(arr, cv2.IMREAD_COLOR)
    if img is None:
        return {"lines": [], "rawText": ""}

    result, _ = engine(img)
    lines = []
    if result:
        for box, text, score in result:
            xs = [p[0] for p in box]
            ys = [p[1] for p in box]
            lines.append({
                "text": text.strip(),
                "score": float(score),
                "x": float(min(xs)),
                "y": float(min(ys)),
                "h": float(max(ys) - min(ys)),
            })

    lines.sort(key=lambda r: (round(r["y"] / 18.0), r["x"]))
    return {
        "lines": lines,
        "rawText": "\n".join(r["text"] for r in lines if r["text"]),
    }
