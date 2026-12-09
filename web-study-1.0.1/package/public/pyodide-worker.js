// LabCore 编程练习测评 Worker（同源版）
// Pyodide 运行时自托管于 public/pyodide/，由主线程通过消息传入完整地址。
// 注意：必须以同源 URL 方式创建 Worker（new Worker(BASE_URL + 'pyodide-worker.js')），
// 不要改回 data-URL 方式——data-URL Worker 的 fetch 会因 opaque origin 触发 CORS 失败。
self.onmessage = async ({ data }) => {
  const runtime = data.runtime
  let ready = false
  try {
    importScripts(runtime + 'pyodide.js')
    const python = await loadPyodide({ indexURL: runtime })
    ready = true
    self.postMessage({ ready: true })
    python.globals.set('submission_source', data.code)
    python.globals.set('submission_input', data.input)
    const output = python.runPython(`
import io
import sys
from contextlib import redirect_stdout

class BoundedOutput(io.StringIO):
    def write(self, text):
        if self.tell() + len(text) > 16000:
            raise ValueError("输出超过 16000 字符")
        return super().write(text)

capture = BoundedOutput()
original_stdin = sys.stdin
try:
    sys.stdin = io.StringIO(submission_input)
    with redirect_stdout(capture):
        exec(compile(submission_source, "<练习代码>", "exec"), {"__name__": "__main__"})
finally:
    sys.stdin = original_stdin
capture.getvalue()
`)
    self.postMessage({ output })
  } catch (error) {
    self.postMessage({ error: String(error).slice(-2000), infrastructure: !ready })
  }
}
