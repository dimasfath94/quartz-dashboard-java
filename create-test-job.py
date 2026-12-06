#!/usr/bin/env python3
"""Create a test job in the scheduler using Python 3.14.7."""

from __future__ import annotations

import argparse
import http.cookiejar
import json
import os
import sys
import uuid
from datetime import datetime, timezone
from urllib.error import HTTPError, URLError
from urllib.parse import unquote, urlparse
from urllib.request import HTTPCookieProcessor, Request, build_opener


def normalize_base_url(raw_url: str) -> str:
    parsed = urlparse(raw_url)
    if parsed.scheme not in {"http", "https"} or not parsed.netloc:
        raise ValueError("BaseUrl must be an absolute HTTP or HTTPS URL.")
    return f"{parsed.scheme}://{parsed.netloc}{parsed.path}".rstrip("/")


def request_json(
    opener,
    method: str,
    url: str,
    *,
    headers: dict[str, str] | None = None,
    payload: dict | None = None,
) -> dict:
    req_headers = {"Accept": "application/json"}
    if headers:
        req_headers.update(headers)

    data: bytes | None = None
    if payload is not None:
        req_headers["Content-Type"] = "application/json"
        data = json.dumps(payload).encode("utf-8")

    req = Request(url, data=data, headers=req_headers, method=method)
    try:
        with opener.open(req) as resp:
            body = resp.read().decode("utf-8")
            return json.loads(body) if body.strip() else {}
    except HTTPError as exc:
        detail = exc.read().decode("utf-8", errors="replace")
        raise RuntimeError(f"HTTP {exc.code} on {method} {url}: {detail}") from exc
    except URLError as exc:
        raise RuntimeError(f"Network error on {method} {url}: {exc.reason}") from exc


def get_csrf_token(opener, cookie_jar: http.cookiejar.CookieJar, base_url: str) -> str:
    req = Request(f"{base_url}/", method="GET")
    try:
        with opener.open(req) as resp:
            header_token = resp.headers.get("X-XSRF-TOKEN") or resp.headers.get("X-CSRF-TOKEN")
            if header_token:
                return unquote(header_token.strip())
    except HTTPError as exc:
        detail = exc.read().decode("utf-8", errors="replace")
        raise RuntimeError(f"HTTP {exc.code} on GET {base_url}/: {detail}") from exc
    except URLError as exc:
        raise RuntimeError(f"Network error on GET {base_url}/: {exc.reason}") from exc

    parsed_base = urlparse(base_url)
    host = (parsed_base.hostname or "").lower()
    target_names = {"xsrf-token", "csrf-token"}

    # Prioritas 1: cocokkan host/domain cookie
    for cookie in cookie_jar:
        cookie_host = cookie.domain.lstrip(".").lower()
        if cookie.name.lower() in target_names and (
            not host
            or cookie_host == host
            or cookie_host == f"{host}.local"
            or host.endswith(f".{cookie_host}")
        ):
            return unquote(cookie.value)

    # Fallback: ambil cookie XSRF/CSRF pertama jika domain berbeda (mis. saat proxy/port)
    for cookie in cookie_jar:
        if cookie.name.lower() in target_names:
            return unquote(cookie.value)

    raise RuntimeError("The scheduler did not provide an XSRF-TOKEN cookie.")


def main() -> int:
    parser = argparse.ArgumentParser(description="Create a test job in the scheduler.")
    parser.add_argument(
        "--base-url",
        default="http://localhost:8080",
        help="Base URL of the scheduler (default: http://localhost:8080)",
    )
    args = parser.parse_args()

    try:
        base_url = normalize_base_url(args.base_url)
    except ValueError as exc:
        print(f"Error: {exc}", file=sys.stderr)
        return 1

    cookie_jar = http.cookiejar.CookieJar()
    opener = build_opener(HTTPCookieProcessor(cookie_jar))

    try:
        csrf_token = get_csrf_token(opener, cookie_jar, base_url)
        auth_status = request_json(opener, "GET", f"{base_url}/api/v1/auth/status")

        if auth_status.get("loginRequired") and not auth_status.get("authenticated"):
            username = os.environ.get("SCHEDULER_LOGIN_USERNAME", "").strip()
            password = os.environ.get("SCHEDULER_LOGIN_PASSWORD", "").strip()

            if not username or not password:
                raise RuntimeError(
                    "Login is required. Set SCHEDULER_LOGIN_USERNAME and "
                    "SCHEDULER_LOGIN_PASSWORD in the scheduler process environment."
                )

            request_json(
                opener,
                "POST",
                f"{base_url}/api/v1/auth/login",
                headers={"X-XSRF-TOKEN": csrf_token},
                payload={"username": username, "password": password},
            )

            csrf_token = get_csrf_token(opener, cookie_jar, base_url)
            auth_status = request_json(opener, "GET", f"{base_url}/api/v1/auth/status")

            if not auth_status.get("authenticated"):
                raise RuntimeError(
                    "The scheduler login request completed, but the session is not authenticated."
                )

        now_utc = datetime.now(timezone.utc)
        suffix = uuid.uuid4().hex[:8]
        timestamp_compact = now_utc.strftime("%Y%m%d-%H%M%S") + f"{now_utc.microsecond // 1000:03d}"
        job_name = f"Test from process script {timestamp_compact}-{suffix}"

        payload = {
            "name": job_name,
            "groupName": "Testing",
            "jobType": "log",
            "parameters": {
                "message": f"Created by create-test-job.py at {now_utc.isoformat()}"
            },
        }

        created_job = request_json(
            opener,
            "POST",
            f"{base_url}/api/v1/jobs",
            headers={"X-XSRF-TOKEN": csrf_token},
            payload=payload,
        )

        triggers = created_job.get("triggers") or []
        print(
            f"Created job '{created_job.get('name')}' with ID {created_job.get('id')}; "
            f"state={created_job.get('state')}; persistent triggers={len(triggers)}."
        )
        return 0
    except RuntimeError as exc:
        print(f"Error: {exc}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())