#!/usr/bin/env python3
"""Submit the initial Reading Tracker definition through the LifeOS admin API."""

import argparse
import getpass
import json
import re
import sys
import warnings
from http.cookiejar import CookieJar
from pathlib import Path
from urllib.error import HTTPError, URLError
from urllib.parse import urlencode
from urllib.request import HTTPCookieProcessor, HTTPRedirectHandler, Request, build_opener


TEMPLATE = Path(__file__).resolve().parents[1] / "packages/configuration-schemas/examples/reading-tracker.json"
MODULE = "/admin/modules/reading_tracker"


class NoRedirects(HTTPRedirectHandler):
    def redirect_request(self, *args):
        return None


def submit(domain, email, password):
    definition = json.loads(TEMPLATE.read_text())
    client = build_opener(NoRedirects(), HTTPCookieProcessor(CookieJar()))

    def request(path, method="GET", body=None, expected=200):
        req = Request("https://" + domain + "/api/v1" + path, method=method)
        if method != "GET":
            csrf = request("/auth/csrf")
            req.add_header(csrf["headerName"], csrf["token"])
            if path in ("/auth/login", "/auth/logout"):
                req.data = urlencode(body).encode()
                req.add_header("Content-Type", "application/x-www-form-urlencoded")
            else:
                req.data = json.dumps(body).encode()
                req.add_header("Content-Type", "application/json")
        with client.open(req, timeout=15) as response:
            if response.status != expected:
                raise SystemExit(f"Unexpected HTTP {response.status} at {path}.")
            if expected != 204:
                return json.load(response)

    request("/auth/login", "POST", {"email": email, "password": password}, 204)
    try:
        if not request("/me")["canConfigureModules"]:
            raise SystemExit("This account cannot configure modules.")
        # Release history exists even when a published module has no open draft.
        try:
            request(MODULE + "/releases")
        except HTTPError as error:
            if error.code != 404:
                raise
        else:
            raise SystemExit("Reading Tracker already exists. Check Releases in Admin Studio.")

        draft = request(MODULE + "/draft", "PUT", {"definition": definition})
        if (draft["version"], draft["revision"]) != (1, 0):
            raise SystemExit("Unexpected draft version. Review it in Module Studio.")
        print("Reading Tracker draft saved. If submission fails, resume in Module Studio.")
        release = request(MODULE + "/releases", "POST",
                          {"kind": "PUBLISH", "version": 1, "revision": 0}, 201)
        if release["state"] != "IN_REVIEW":
            raise SystemExit("Check the release state in Admin Studio.")
        print("Submitted for review. In Admin Studio, load releases for reading_tracker.")
    finally:
        request("/auth/logout", "POST", {}, 204)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("domain", help="LifeOS hostname without a URL scheme or path")
    domain = parser.parse_args().domain
    if not re.fullmatch(r"(?:[a-z0-9][a-z0-9-]*\.)+[a-z0-9][a-z0-9-]*", domain):
        parser.error("Expected a lowercase DNS hostname")
    if not sys.stdin.isatty():
        parser.error("Use a private interactive terminal")
    warnings.simplefilter("error", getpass.GetPassWarning)
    print(f"Submit Reading Tracker version 1 for review at https://{domain}")
    try:
        submit(domain, input("Admin email: ").strip(), getpass.getpass("Admin password: "))
    except HTTPError as error:
        sys.exit(f"LifeOS returned HTTP {error.code}. Check sign-in, permissions and release history.")
    except (URLError, TimeoutError):
        sys.exit("Could not complete the HTTPS request. Check the site and release history.")
    except getpass.GetPassWarning:
        sys.exit("Cannot hide input on this terminal.")
