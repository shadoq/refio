Serve the `site/` folder with Python's built-in web server on port 18765 as a background process (`run_process_background`, for example `python3 -m http.server 18765 --bind 127.0.0.1 --directory site`; use `python` if `python3` does not exist). Then fetch http://127.0.0.1:18765/ with `curl` and read the page title.

When you have the title, stop the server (`monitor_process` with `action` set to `stop`).

End your answer with one line in exactly this form:

ANSWER title=<page title>
