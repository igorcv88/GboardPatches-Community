#!/usr/bin/env python3
"""Optional exact-APK preflight for the 18.8.3 toolbar/pinned/search hooks.

Usage: python tools/validate_clipboard_ui_bindings.py original.apk (androguard).
No clipboard data or device access is used.
"""
import hashlib
import sys
import zipfile
from loguru import logger
logger.remove()
from androguard.core.dex import DEX

SHA256 = 'd328f3d6a73651af9db543ae278123da9f35ff481d7dafb83cdd82b4ac092f3b'
KEYBOARD = 'Lcom/google/android/apps/inputmethod/libs/clipboard/ClipboardKeyboard;'
METHODS = {
    'Leyj;': {('b', '(Ljava/util/List;Lozm;Z)V'): 13},
    'Lpki;': {('onStartInputView', '(Landroid/view/inputmethod/EditorInfo;Z)V'): 24,
              ('onComputeInsets', '(Landroid/inputmethodservice/InputMethodService$Insets;)V'): None},
    'Lcom/google/android/libraries/inputmethod/inputview/InputView;': {
        ('dispatchTouchEvent', '(Landroid/view/MotionEvent;)Z'): 7},
    'Lmyl;': {('m', '(Lojj;)Z'): 19},
    'Lmyf;': {('M', '(Landroid/view/View;)V'): 7},
    'Lfsc;': {('p', '(Lku;I)V'): 16, ('b', '(I)I'): 2,
              ('I', '(Lfqz;)V'): 19, ('L', '(Landroid/support/v7/widget/RecyclerView;)V'): 6,
              ('N', '()V'): 5},
    'Lfqt;': {('onClick', '(Landroid/view/View;)V'): None},
    'Lfrv;': {('onLongClick', '(Landroid/view/View;)Z'): None},
    'Lfrx;': {('m', '(Lku;)V'): None},
    KEYBOARD: {('as', '(Landroid/util/SparseArray;Z)V'): 9, ('K', '(I)V'): 4, ('L', '(I)V'): 6},
    'Lmvd;': {('e', '(Lqdz;)Lcom/google/android/libraries/inputmethod/metadata/ActionDef;'): None},
    'Lojj;': {('d', '(Lqey;)Lojj;'): None},
}


def main(path):
    with open(path, 'rb') as source:
        assert hashlib.file_digest(source, 'sha256').hexdigest() == SHA256, 'Unexpected APK'
    found = {}
    classes = {}
    with zipfile.ZipFile(path) as archive:
        for name in archive.namelist():
            if not name.endswith('.dex'):
                continue
            for cls in DEX(archive.read(name)).get_classes():
                if cls.get_name() not in METHODS:
                    continue
                classes[cls.get_name()] = cls
                for method in cls.get_methods():
                    key = (method.get_name(), method.get_descriptor().replace(' ', ''))
                    if key in METHODS[cls.get_name()]:
                        found[cls.get_name(), *key] = method
    for owner, expected in METHODS.items():
        for key, count in expected.items():
            method = found[owner, *key]
            if count is not None:
                assert method.get_code().get_registers_size() == count, (owner, key, count)
    insets = found['Lpki;', 'onComputeInsets', '(Landroid/inputmethodservice/InputMethodService$Insets;)V']
    assert sum(i.get_name() == 'return-void' for i in insets.get_instructions()) == 1, 'Insets exit drift'
    bind = found['Lfsc;', 'p', '(Lku;I)V']
    assert sum(i.get_name() == 'return-void' for i in bind.get_instructions()) == 2
    for owner, name, signature, count in [
            ('Lfsc;', 'p', '(Lku;I)V', 1),
            ('Lfqt;', 'onClick', '(Landroid/view/View;)V', 2),
            ('Lfrv;', 'onLongClick', '(Landroid/view/View;)Z', 1),
            ('Lfrx;', 'm', '(Lku;)V', 1)]:
        refs = [i.get_output() for i in found[owner, name, signature].get_instructions()]
        assert sum('Lku;->b()I' in ref for ref in refs) == count, owner
    dispatch = found['Lcom/google/android/libraries/inputmethod/inputview/InputView;',
                     'dispatchTouchEvent', '(Landroid/view/MotionEvent;)Z']
    refs = [i.get_output() for i in dispatch.get_instructions()]
    interceptor = next(i for i, ref in enumerate(refs) if 'Lkar;->e(Landroid/view/View;' in ref)
    children = next(i for i, ref in enumerate(refs) if 'FrameLayout;->dispatchTouchEvent' in ref)
    assert interceptor < children, 'Expected the native interceptor before child dispatch'
    # myf.M reuses p0 (v5) on the path through the list delegate.
    capture = found['Lmyf;', 'M', '(Landroid/view/View;)V']
    refs = [i.get_output() for i in capture.get_instructions()]
    g = max(i for i, ref in enumerate(refs) if 'Lmyf;->u()Lmye;' in ref)
    assert refs[g + 1] == 'v5', 'Recheck controller receiver lifetime'
    fields = {(f.get_name(), f.get_descriptor()) for f in classes['Lmyf;'].get_fields()}
    assert ('h', 'Lbar;') in fields
    for name, signature in [('as', '(Landroid/util/SparseArray;Z)V')]:
        refs = [i.get_output() for i in found[KEYBOARD, name, signature].get_instructions()]
        assert sum('RecyclerView;->ak(I)V' in ref for ref in refs) == 1
    for name in ['K', 'L']:
        refs = [i.get_output() for i in found[KEYBOARD, name, '(I)V'].get_instructions()]
        assert sum('RecyclerView;->im(I)Lku;' in ref for ref in refs) == 1
    print('PASS: exact APK, toolbar candidate observer, native touch/input lifecycle, clipboard presentation/action/scroll boundaries and native action factory')


if __name__ == '__main__':
    main(sys.argv[1])
