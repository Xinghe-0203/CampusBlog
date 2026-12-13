#!/usr/bin/env python3
"""Exercise an isolated campus-circle JAR, including SMTP delivery to a local test mailbox."""
import argparse
from contextlib import contextmanager
from email import policy
from email.parser import BytesParser
import json
import os
from pathlib import Path
import queue
import re
import secrets
import socket
import socketserver
import subprocess
import tempfile
import threading
import time
import urllib.error
import urllib.request


class Mailbox(socketserver.StreamRequestHandler):
    def reply(self, code):
        self.wfile.write(code + b"\r\n")

    def handle(self):
        self.reply(b"220 local-fixture SMTP")
        data = None
        while line := self.rfile.readline(65537):
            if len(line) > 65536:
                return
            if data is not None:
                if line == b".\r\n":
                    self.server.inbox.put(b"".join(data))
                    data = None
                    self.reply(b"250 accepted")
                else:
                    data.append(line[1:] if line.startswith(b"..") else line)
                continue
            command = line.split(maxsplit=1)[0].upper()
            if command == b"DATA":
                data = []
                self.reply(b"354 end with a dot")
            elif command == b"QUIT":
                self.reply(b"221 bye")
                return
            elif command in {b"EHLO", b"HELO", b"MAIL", b"RCPT", b"NOOP", b"RSET"}:
                self.reply(b"250 local-fixture")
            else:
                self.reply(b"502 command not supported")


@contextmanager
def mail_fixture():
    with socketserver.ThreadingTCPServer(("127.0.0.1", 0), Mailbox) as server:
        server.daemon_threads = True
        server.inbox = queue.Queue()
        thread = threading.Thread(target=server.serve_forever, daemon=True)
        thread.start()
        try:
            yield server
        finally:
            server.shutdown()
            thread.join()


def free_port():
    with socket.socket() as listener:
        listener.bind(("127.0.0.1", 0))
        return listener.getsockname()[1]


def smoke(jar):
    port = free_port()
    base = f"http://127.0.0.1:{port}"
    strong_password = "DemoPass42!" + secrets.token_hex(8)

    def http(path, body=None, token=None, method=None, status=200):
        headers = {"User-Agent": "campus-circle CI smoke"}
        if token:
            headers["Authorization"] = "Bearer " + token
        if body is not None:
            headers["Content-Type"] = "application/json"
            body = json.dumps(body).encode()
        request = urllib.request.Request(base + path, body, headers, method=method)
        try:
            response = urllib.request.urlopen(request, timeout=10)
        except urllib.error.HTTPError as error:
            response = error
        with response:
            payload = response.read()
            assert response.status == status, (path, response.status, payload[:200])
            return payload, response.headers

    def api(path, data=None, token=None, method=None):
        result = json.loads(http("/api" + path, data, token, method)[0])
        assert result["code"] == 200, (path, result.get("code"), result.get("message"))
        return result.get("data")

    def login(username):
        return api("/user/login", {"username": username, "password": strong_password})

    with tempfile.TemporaryDirectory(prefix="campus-smoke-") as temp, mail_fixture() as smtp:
        work = Path(temp)
        env = {
            "SERVER_PORT": port,
            "DB_TYPE": "sqlite",
            "DB_URL_SQLITE": "jdbc:sqlite:campus-smoke.db",
            "ADMIN_DEFAULT_PASSWORD": strong_password,
            "MAIL_HOST": "127.0.0.1",
            "MAIL_PORT": smtp.server_address[1],
            "MAIL_USERNAME": "sender@example.test",
            "MAIL_FROM": "sender@example.test",
            "MAIL_SMTP_AUTH": "false",
            "MAIL_STARTTLS_ENABLED": "false",
            "MAIL_SSL_ENABLED": "false",
        }
        (work / ".env").write_text("".join(f"{k}={v}\n" for k, v in env.items()), encoding="utf-8")
        # Don't inherit deployment credentials or alternate databases from the caller.
        keep = {"PATH", "JAVA_HOME", "HOME", "SYSTEMROOT", "WINDIR", "TMP", "TEMP", "LANG", "LC_ALL"}
        child_env = {key: value for key, value in os.environ.items() if key.upper() in keep}
        java = str(Path(child_env["JAVA_HOME"]) / "bin" / ("java.exe" if os.name == "nt" else "java")) \
            if "JAVA_HOME" in child_env else "java"
        log_path = work / "application-startup.log"
        with log_path.open("w") as log:
            process = subprocess.Popen(
                [java, "-jar", str(jar), "--server.address=127.0.0.1", "--spring.profiles.active=prod"],
                cwd=work, env=child_env, stdout=log, stderr=subprocess.STDOUT,
            )
            try:
                for _ in range(160):
                    if process.poll() is not None:
                        raise RuntimeError("campus-circle stopped before health was ready")
                    try:
                        if json.loads(http("/actuator/health")[0])["status"] == "UP":
                            break
                    except (OSError, AssertionError):
                        time.sleep(0.25)
                else:
                    raise RuntimeError("campus-circle never became healthy")

                html, headers = http("/")
                assert headers.get_content_type() == "text/html"
                assets = re.findall(rb'(?:src|href)="(/assets/[^"]+)"', html)
                assert assets, "no built Vue assets in entry document"
                for asset in assets:
                    data, meta = http(asset.decode())
                    assert data and meta.get_content_type() not in ("text/html", "application/json")
                assert http("/circle")[0] == html and http("/admin/users")[0] == html
                http("/assets/missing.js", status=404)
                http("/api/user/devices", status=401)
                assert api("/post/list") is not None
                assert (work / "campus-smoke.db").is_file()
                assert (work / "data/.campus-blog/jwt.key").is_file()
                print("Single JAR: root, deep links, embedded assets, separate protected API, env port and SQLite path.")

                admin = login("admin")
                admin_id = admin["id"]
                email = "student@example.test"
                username = "campusreader"
                api("/auth/register/send-code", {"email": email, "username": username})
                sent = BytesParser(policy=policy.default).parsebytes(smtp.inbox.get(timeout=12))
                assert email in sent["To"]
                assert "校园圈" in str(sent["Subject"]), "wrong registration mail identity"
                part = sent.get_body(preferencelist=("html", "plain"))
                assert part and "校园圈" in part.get_content(), "wrong registration email content"
                code = re.search(r'class="code">([A-Z0-9]{4,10})<', part.get_content())
                assert code, "mail did not contain a verification code"
                api("/auth/register/verify", {
                    "email": email, "username": username, "password": strong_password,
                    "nickname": "校园测试同学", "code": code[1],
                })

                user = login(username)
                token = user["token"]
                http("/api/admin/users", token=token, status=403)
                posted = api("/post", {
                    "title": "校园项目测试笔记",
                    "content": "## 本周实验\n\n这是一份隔离环境的内容。",
                    "category": "technology",
                    "tagNames": ["实验"],
                }, token)
                assert api(f"/post/{posted}")["title"] == "校园项目测试笔记"
                topic = api("/topic", {"name": "校园实测", "description": "隔离烟雾测试"}, token)
                circle = api("/circle/post", {"content": "校园圈子测试", "topicIds": [topic]}, token)
                assert api(f"/circle/post/{circle}")["content"] == "校园圈子测试"
                found = api(f"/circle/feed/recommend?pageNum=1&pageSize=10&sort=hot&topicId={topic}")
                assert [row["id"] for row in found] == [circle]
                assert api(f"/circle/bookmarks/{circle}", token=token, method="PUT") is True
                assert api(f"/circle/bookmarks/{circle}", token=token, method="PUT") is True
                assert api(f"/circle/bookmarks/status?postIds={circle}", token=token) == [circle]
                assert api(f"/circle/bookmarks/status?postIds={circle}", token=admin["token"]) == []
                assert [item["id"] for item in api("/circle/bookmarks?pageNum=1&pageSize=5", token=token)["records"]] == [circle]
                http("/api/circle/bookmarks?pageNum=1&pageSize=5", status=401)
                assert api(f"/circle/bookmarks/{circle}", token=token, method="DELETE") is False
                assert api(f"/circle/bookmarks/status?postIds={circle}", token=token) == []
                api("/follow", {"targetUserId": admin_id}, token)
                api("/message", {"receiverId": admin_id, "content": "事务测试消息"}, token)
                assert api("/message/received", token=admin["token"])["records"]
                print("Community flow: local SMTP signup, student login, admin boundary, article, circle, topic discovery, private bookmarks, follow, message.")
            except Exception:
                # Report only the exception. Do not echo the log, email code, JWT, or credentials.
                raise
            finally:
                process.terminate()
                try:
                    process.wait(timeout=10)
                except subprocess.TimeoutExpired:
                    process.kill()
                    process.wait()


if __name__ == "__main__":
    command = argparse.ArgumentParser(description=__doc__)
    command.add_argument("jar", type=Path, help="packaged campus-circle JAR")
    options = command.parse_args()
    smoke(options.jar.resolve(strict=True))
