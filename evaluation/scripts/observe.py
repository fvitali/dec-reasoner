#!/usr/bin/env python3
# SPDX-License-Identifier: MIT
"""Library: configuration per engine, expected outcome of a case for an engine, observation of the ASK queries, verdict, cases of a slice.
Not a command; used by measure.py."""
import importlib.util, os, sys, time
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import dec1  # noqa: E402

_spec = importlib.util.spec_from_file_location("r5j", os.path.join(HERE, "fuseki_run.py"))
r5j = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(r5j)
B = dec1.B


def config_for(engine, work):
    dec1.ENGINE = "full" if engine == "rdfs" else engine
    if engine == "rdfs":
        return B + "/config-check-rdfs.ttl"
    return dec1.derive_config("config-check-owl.ttl", work)


def expected_of(r, eng):
    t = r[eng]
    return t.startswith("trovato"), ("e anche nella realta" in t) if r["tipo"] == "T1" else None


def observe(srv, rows, cap, t0):
    obs = {}
    for r in rows:
        o = {}
        for k, q in r["asks"].items():
            o[k] = r5j.ask(srv, q, max(5, cap - (time.time() - t0)))[1]
        obs[r["id"]] = o
    return obs


def verdict(r, o, eng):
    ef, er = expected_of(r, eng)
    if r["tipo"] == "T1":
        got, real = o.get("mondo"), o.get("realta")
        return ef, got, (got == ef and (not ef or real == er))
    got = o.get("x")
    return ef, got, got == ef


def slice_cases(rows, text):
    """Casi attesi i cui mondi stanno tutti nel testo della fetta."""
    out = []
    for r in rows:
        ws = [w.strip() for w in r["mondi"].split("|")]
        if all("<%s%s>" % (dec1.EX, w[3:]) in text for w in ws):
            out.append(r)
    return out
