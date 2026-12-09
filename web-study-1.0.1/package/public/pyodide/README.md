# 浏览器 Python 运行环境

本目录保留随本次练习功能提供的 Pyodide 运行文件，供同源 `pyodide-worker.js` 使用。
`pyodide-lock.json` 中的运行环境信息为 Pyodide `0.28.0.dev0`、Python `3.13.2`。
文件按同一套本地资源提交，已验证基本输入、输出和 Python 异常处理。

- Pyodide 源码：https://github.com/pyodide/pyodide
- Pyodide 许可：本目录 `LICENSE`（Mozilla Public License 2.0）
- CPython 源码：https://github.com/python/cpython/tree/v3.13.2
- Python 许可：本目录 `PYTHON-LICENSE`

部署时保留本目录中的 JS、WASM、标准库 ZIP 和锁文件，勿将 HTML 错误响应当作运行库文件。
