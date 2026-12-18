"""只对本次请求中的卡片评分，不加载卡片快照，也不连接数据库。"""
import os
import threading
from pathlib import Path
from time import perf_counter

import torch
import uvicorn
from fastapi import FastAPI, HTTPException
from pydantic import BaseModel, Field, PositiveInt
from transformers import AutoModelForSequenceClassification, AutoTokenizer


home = Path(os.environ.get("BGE_HOME", Path(__file__).resolve().parents[3] / "BGE-local"))
model_dir = home / "model"
torch.set_num_threads(int(os.environ.get("BGE_THREADS", "6")))
torch.set_num_interop_threads(1)
tokenizer = AutoTokenizer.from_pretrained(model_dir, local_files_only=True)
model = AutoModelForSequenceClassification.from_pretrained(
    model_dir, local_files_only=True, use_safetensors=True
).eval()
lock = threading.Lock()
app = FastAPI(title="BGE 动态学习卡片评分")


class Document(BaseModel):
    itemPk: PositiveInt
    text: str = Field(min_length=1, max_length=4096)


class RankRequest(BaseModel):
    query: str = Field(min_length=1, max_length=240)
    documents: list[Document] = Field(min_length=1, max_length=16)


@app.get("/health")
def health():
    return {"model": "BAAI/bge-reranker-v2-m3", "source": "request", "device": "cpu"}


@app.post("/rerank")
def rerank(request: RankRequest):
    docs = request.documents
    if not request.query.strip() or any(not d.text.strip() for d in docs):
        raise HTTPException(422, "查询和卡片文本不能为空")
    if len({d.itemPk for d in docs}) != len(docs):
        raise HTTPException(422, "请求中存在重复卡片主键")

    with lock, torch.inference_mode():
        start = perf_counter()
        pairs = tokenizer([request.query] * len(docs), [d.text for d in docs],
                          truncation=True, max_length=384, padding=False)
        # 将长度相近的卡片放在一起推理，按原索引关联主键。
        order = sorted(range(len(docs)), key=lambda i: len(pairs["input_ids"][i]))
        results = []
        for offset in range(0, len(order), 4):
            indices = order[offset:offset + 4]
            batch = tokenizer.pad(
                [{key: values[i] for key, values in pairs.items()} for i in indices],
                padding=True, return_tensors="pt", verbose=False
            )
            scores = model(**batch).logits.flatten().sigmoid().tolist()
            results.extend({"itemPk": docs[i].itemPk, "score": score}
                           for i, score in zip(indices, scores, strict=True))
        results.sort(key=lambda row: -row["score"])
        return {"results": results, "rank_ms": round((perf_counter() - start) * 1000, 2)}


if __name__ == "__main__":
    uvicorn.run(app, host="127.0.0.1", port=8002, access_log=False)
