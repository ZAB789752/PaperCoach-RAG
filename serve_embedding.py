"""
本地嵌入服务，供 Java 侧 HttpEmbeddingClient 调用。

    POST /embed   {"text": "..."}
                  -> {"embedding": [...], "dim": 1024, "backend": "bge-m3"}

用法：
    py serve_embedding.py --model-dir ./models/bge-m3 --port 8000

使用本地 BGE-M3 权重。加载失败时停止本服务，后端保留文字查重。

注意：输出向量已做 L2 归一化。openGauss 侧索引为 vector_l2_ops，
单位向量下 L2 距离与余弦相似度排序等价。
"""
import argparse
import json
import sys
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

DIM = 1024
MODEL = None
BACKEND = "bge-m3"


def embed(text):
    if MODEL is None:
        raise RuntimeError("本地模型未加载")
    out = MODEL.encode([text], normalize_embeddings=True)[0]
    return [float(x) for x in out]


class Handler(BaseHTTPRequestHandler):
    # 默认是 HTTP/1.0，Java 的 HttpURLConnection 会因连接被提前关闭而读不到响应头。
    # 固定为 1.1，并始终给出 Content-Length，保证长连接可用。
    protocol_version = "HTTP/1.1"

    def _read_body(self):
        """读取请求体，同时支持 Content-Length 与 Transfer-Encoding: chunked。

        Java 的 RestClient 在部分情况下以 chunked 方式发送请求体，
        只读 Content-Length 会读到空串，导致每条查询都被编码成同一个向量。
        """
        te = (self.headers.get("Transfer-Encoding") or "").lower()
        if "chunked" in te:
            data = b""
            while True:
                line = self.rfile.readline().strip()
                if not line:
                    break
                size = int(line.split(b";")[0], 16)
                if size == 0:
                    self.rfile.readline()
                    break
                data += self.rfile.read(size)
                self.rfile.readline()
            return data or b"{}"

        length = int(self.headers.get("Content-Length", "0"))
        return self.rfile.read(length) if length else b"{}"

    def do_POST(self):  # noqa: N802
        if self.path != "/embed":
            self.send_error(404, "only POST /embed is supported")
            return

        raw = self._read_body()
        try:
            payload = json.loads(raw.decode("utf-8"))
            text = payload.get("text", "")
        except json.JSONDecodeError:
            self.send_error(400, "invalid json")
            return

        vec = embed(text)
        body = json.dumps({"embedding": vec, "dim": len(vec), "backend": BACKEND},
                          ensure_ascii=False).encode("utf-8")

        self.send_response(200)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def log_message(self, fmt, *args):
        sys.stderr.write("%s - %s\n" % (self.address_string(), fmt % args))


def main():
    global MODEL

    ap = argparse.ArgumentParser()
    ap.add_argument("--model-dir", default="./models/bge-m3")
    ap.add_argument("--port", type=int, default=8000)
    args = ap.parse_args()

    try:
        from sentence_transformers import SentenceTransformer

        print(f"加载模型: {args.model_dir} ...")
        MODEL = SentenceTransformer(args.model_dir)
        dim = MODEL.get_sentence_embedding_dimension()
        if dim != DIM:
            raise SystemExit(f"模型输出 {dim} 维，与表定义 {DIM} 维不一致")
        print("模型加载完成")
    except Exception as exc:
        raise SystemExit(f'无法加载本地模型，已停止以避免混用向量: {exc}')

    server = ThreadingHTTPServer(("127.0.0.1", args.port), Handler)
    print(f"嵌入服务已启动: http://localhost:{args.port}/embed  后端={BACKEND}")
    server.serve_forever()


if __name__ == "__main__":
    main()

