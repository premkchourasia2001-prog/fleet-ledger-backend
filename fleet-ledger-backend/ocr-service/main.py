from io import BytesIO
from fastapi import FastAPI, File, UploadFile
from PIL import Image
import pytesseract

app = FastAPI()

@app.get("/health")
def health():
    return {"status": "ok"}

@app.post("/ocr")
@app.post("/")
async def extract_ocr(file: UploadFile = File(...)):
    data = await file.read()
    image = Image.open(BytesIO(data))
    text = pytesseract.image_to_string(image)
    return {"text": text}
