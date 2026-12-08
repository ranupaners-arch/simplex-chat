#!/usr/bin/env python3
"""Mengisi server pribadi Ranupane ke src/Simplex/Chat/Operators/Presets.hs saat build CI.

Server diambil dari env SIMPLEX_SMP_SERVER dan SIMPLEX_XFTP_SERVER (GitHub Secret), boleh lebih dari satu
dipisah baris baru. Isinya (password create-queue) tidak pernah dicetak: password di-mask di log Actions.
Kalau dua-duanya kosong, file tidak diubah dan app memakai preset upstream.
Exit 1 kalau hanya salah satu yang diisi atau formatnya salah.
"""

import os
import re
import sys

PRESETS = "src/Simplex/Chat/Operators/Presets.hs"
SERVER_RE = {
    "smp": re.compile(r"^smp://[A-Za-z0-9_-]{43}=?:[A-Za-z0-9_.~!$&'()*+,;=-]+@[a-z0-9.-]+(,[a-z0-9.-]+)*(:[0-9]{1,5})?$"),
    "xftp": re.compile(r"^xftp://[A-Za-z0-9_-]{43}=?:[A-Za-z0-9_.~!$&'()*+,;=-]+@[a-z0-9.-]+(,[a-z0-9.-]+)*(:[0-9]{1,5})?$"),
    # server notifikasi tanpa password
    "ntf": re.compile(r"^ntf://[A-Za-z0-9_-]{43}=?@[a-z0-9.-]+(,[a-z0-9.-]+)*(:[0-9]{1,5})?$"),
}


def servers(env, proto):
    srvs = [s.strip() for s in os.environ.get(env, "").splitlines() if s.strip()]
    for s in srvs:
        if not SERVER_RE[proto].match(s):
            sys.exit(f"::error::{env} bukan alamat {proto}://fingerprint:password@host[:port] yang valid")
        if proto == "ntf":
            continue
        # password = bagian setelah fingerprint sampai '@'
        password = s.split("://", 1)[1].split("@", 1)[0].split(":", 1)[1]
        print(f"::add-mask::{password}", flush=True)
    return srvs


def inject(src, name, srvs):
    old = f"{name} = []\n"
    if src.count(old) != 1:
        sys.exit(f"::error::{name} = [] tidak ditemukan tepat satu kali di {PRESETS}")
    literals = ", ".join('"' + s + '"' for s in srvs)
    return src.replace(old, name + " = [" + literals + "]\n")


def main():
    smp = servers("SIMPLEX_SMP_SERVER", "smp")
    xftp = servers("SIMPLEX_XFTP_SERVER", "xftp")
    ntf = servers("SIMPLEX_NTF_SERVER", "ntf")
    if not smp and not xftp:
        print("server pribadi tidak di-set: memakai preset upstream")
        return
    if not smp or not xftp:
        sys.exit("::error::SIMPLEX_SMP_SERVER dan SIMPLEX_XFTP_SERVER harus di-set dua-duanya")
    with open(PRESETS, encoding="utf-8") as f:
        src = f.read()
    src = inject(src, "ranupaneSMPServers", smp)
    src = inject(src, "ranupaneXFTPServers", xftp)
    if ntf:
        src = inject(src, "ranupaneNtfServers", ntf)
    with open(PRESETS, "w", encoding="utf-8") as f:
        f.write(src)
    print(f"server pribadi diisi ke {PRESETS}: {len(smp)} SMP, {len(xftp)} XFTP, {len(ntf)} NTF")


if __name__ == "__main__":
    main()
