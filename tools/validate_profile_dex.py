#!/usr/bin/env python3
"""Match the Community profile against declarations, never just DEX references."""
from hashlib import sha256
from pathlib import Path
import json
import sys
from zipfile import ZipFile
from loguru import logger
from androguard.core.dex import DEX

APK_SHA = 'd328f3d6a73651af9db543ae278123da9f35ff481d7dafb83cdd82b4ac092f3b'
PROFILE = Path(__file__).resolve().parents[1] / 'patches/src/main/resources/gboard/gboard-version-bindings.json'


def declarations(bindings):
    for key, spec in bindings.items():
        kind = spec['kind']
        if kind == 'type':
            if spec['source']['binding'] not in bindings:
                raise ValueError(key)
            continue
        if kind == 'method':
            name = spec['method_name']
            desc = '(' + ''.join(spec['parameter_types']) + ')' + spec['return_type']
        elif kind == 'field':
            name, desc = spec['field_name'], spec['field_type']
        else:
            raise ValueError(key)
        yield key, (spec['class_type'], name, desc)


def check(apk):
    if sha256(apk.read_bytes()).hexdigest() != APK_SHA:
        raise SystemExit('Expected original 18.8.3.1022711984 arm64 APK')
    expected = dict(declarations(json.loads(PROFILE.read_text())['bindings']))
    owners = {item[0] for item in expected.values()}
    found = set()
    with ZipFile(apk) as archive:
        for name in archive.namelist():
            if not name.startswith('classes') or not name.endswith('.dex'):
                continue
            for cls in DEX(archive.read(name)).get_classes():
                if cls.get_name() in owners:
                    for member in [*cls.get_fields(), *cls.get_methods()]:
                        found.add((cls.get_name(), member.get_name(), member.get_descriptor().replace(' ', '')))
    missing = {key: decl for key, decl in expected.items() if decl not in found}
    if missing:
        raise SystemExit(str(missing))
    print(f'PASS: {len(expected)} profile method/field contracts in original DEX')


if __name__ == '__main__':
    logger.remove()
    check(Path(sys.argv[1]))
