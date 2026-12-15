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


# Reflection-only contracts have no patch-time method injection.
RUNTIME_DECLARATIONS = {
    'catalog.map': ('Lmyf;', 'h', 'Lbar;'),
    'catalog.size': ('Lbar;', 'size', '()I'),
    'catalog.value': ('Lbar;', 'g', '(I)Ljava/lang/Object;'),
    'catalog.get': ('Lbar;', 'get', '(Ljava/lang/Object;)Ljava/lang/Object;'),
    'catalog.token': ('Lmvd;', 'b', 'Ljava/lang/String;'),
    'catalog.icon': ('Lmvd;', 'c', 'I'),
    'catalog.drawable': ('Lmvd;', 'd', 'Landroid/graphics/drawable/Icon;'),
    'catalog.label_id': ('Lmvd;', 'e', 'I'),
    'catalog.label': ('Lmvd;', 'h', '(Landroid/content/Context;)Ljava/lang/String;'),
    'catalog.action': ('Lmvd;', 'e', '(Lqdz;)Lcom/google/android/libraries/inputmethod/metadata/ActionDef;'),
    'catalog.disabled': ('Lmvd;', 'p', '()Z'),
    'catalog.entries': ('Lcom/google/android/libraries/inputmethod/metadata/ActionDef;', 'd', 'Lwyx;'),
    'catalog.event': ('Lojj;', 'd', '(Lqey;)Lojj;'),
    'catalog.dispatch': ('Lpki;', 'ay', '(Lojj;)Z'),
    'logo.bound': ('Lcom/google/android/libraries/inputmethod/widgets/SoftKeyView;', 'e',
                   'Lcom/google/android/libraries/inputmethod/metadata/SoftKeyDef;'),
    'backup.dispatch': ('Lnhk;', 'c', '(Landroid/content/Context;Ljava/util/Map;)Z'),
    'backup.providers': ('Lnhe;', 'c', '(Landroid/content/Context;Ljava/lang/Class;)Lwze;'),
    'backup.category': ('Lnhn;', 'a', '()Ljava/lang/String;'),
    'backup.id': ('Lnhn;', 'b', '()Ljava/lang/String;'),
}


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
    expected.update(RUNTIME_DECLARATIONS)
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
    print(f'PASS: {len(expected)} profile and runtime method/field contracts in original DEX')


if __name__ == '__main__':
    logger.remove()
    check(Path(sys.argv[1]))
