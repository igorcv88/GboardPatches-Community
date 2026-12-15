#!/usr/bin/env python3
"""Optional exact-APK ABI check. Usage: python ...py original.apk (requires androguard)."""
import hashlib
import sys
import zipfile

from loguru import logger
logger.remove()
from androguard.core.dex import DEX

EXPECTED_SHA256 = "d328f3d6a73651af9db543ae278123da9f35ff481d7dafb83cdd82b4ac092f3b"
# Every obfuscated method called by the production adapter, plus the patched entry/exit.
METHODS = {
    "Leva;": {("I", "()Z")},
    "Lokc;": {("K", "(Loki;Lojw;Ljava/util/Map;)Z")},
    "Lfqx;": {
        ("x", "()Z"), ("k", "()V"),
        ("z", "(Landroid/content/Context;Lfqz;ZIZLqgi;Z)Landroid/view/View;"),
    },
    "Leyj;": {("B", "(Landroid/view/View;Lqgi;)V")},
    "Lfqz;": {("i", "()Ljava/lang/String;"), ("m", "()Z")},
    "Lrbj;": {("<init>", "()V"), ("a", "()Lrbk;"), ("b", "(Lrbl;)V"),
              ("d", "(Ljava/lang/String;)V"), ("e", "(Ljava/util/List;)V")},
    "Lrbg;": {("c", "(Ljava/util/Map;Lpvy;)V")},
    "Lrbf;": {("c", "(Lrbl;Z)V")},
    "Lrjb;": {("d", "()Z")},
    "Lodi;": {("x", "(Ljava/lang/String;Ljava/lang/String;Landroid/view/inputmethod/EditorInfo;)Z")},
}
FIELDS = {
    "Lfqx;": {("m", "Landroid/view/inputmethod/EditorInfo;"), ("k", "Lwyx;"), ("l", "Lpho;")},
    "Lfqz;": {("e", "Lj$/time/Instant;")},
    "Lqgi;": {("a", "Lqgi;")}, "Lpvy;": {("c", "Lpvy;")}, "Lrbl;": {("c", "Lrbl;")},
}


def main(path):
    with open(path, "rb") as source:
        assert hashlib.file_digest(source, "sha256").hexdigest() == EXPECTED_SHA256, "Unexpected APK"
    found = {}
    with zipfile.ZipFile(path) as archive:
        for name in archive.namelist():
            if name.endswith(".dex"):
                for cls in DEX(archive.read(name)).get_classes():
                    if cls.get_name() in METHODS.keys() | FIELDS.keys():
                        found[cls.get_name()] = cls
    for name, expected in METHODS.items():
        actual = {(m.get_name(), m.get_descriptor().replace(" ", "")) for m in found[name].get_methods()}
        assert expected <= actual, (name, expected - actual)
    for name, expected in FIELDS.items():
        actual = {(f.get_name(), f.get_descriptor()) for f in found[name].get_fields()}
        assert expected <= actual, (name, expected - actual)
    creation = next(m for m in found["Lfqx;"].get_methods() if m.get_name() == "x")
    assert creation.get_code().get_registers_size() == 14
    assert next(creation.get_instructions()).get_name() == "iget-object"
    activation = next(m for m in found["Lokc;"].get_methods() if m.get_name() == "K")
    activation_code = [i.get_output() for i in activation.get_instructions()]
    assert any("Lokd;->dA()Landroid/view/inputmethod/EditorInfo;" in i for i in activation_code)
    assert any("Lokd;->U()Landroid/view/inputmethod/EditorInfo;" in i for i in activation_code)
    assert any(i.get_name() == "if-ne" for i in activation.get_instructions())
    gate = next(m for m in found["Leva;"].get_methods() if m.get_name() == "I")
    assert any("Lodi;->K(Landroid/view/inputmethod/EditorInfo;)Z" in i.get_output() for i in gate.get_instructions())
    privacy = next(m for m in found["Lodi;"].get_methods() if m.get_name() == "K")
    privacy_code = [i.get_output() for i in privacy.get_instructions()]
    assert any("EditorInfo;->imeOptions I" in i for i in privacy_code)
    assert any("16777216" in i for i in privacy_code)
    print("PASS: native context-selection producer and real incognito predicate verified")
    print("PASS: exact APK hash, all Termux clipboard native bindings, and x() register shape")


if __name__ == "__main__":
    main(sys.argv[1])
