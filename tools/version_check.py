"""One version, written the Python way (2.0.0rc1) or the display way (2.0.0-rc.1)."""

import re

_FINAL = re.compile(r"^(\d+(?:\.\d+)*)$")
_PEP = re.compile(r"^(\d+(?:\.\d+)*)(a|b|rc)(\d+)$")
_DISPLAY = re.compile(r"^(\d+(?:\.\d+)*)-(alpha|beta|rc)\.(\d+)$")
_LABEL = {"a": "alpha", "b": "beta", "rc": "rc"}


def canonical(version: str) -> str:
    """Return one spelling so that equal versions compare equal."""
    if match := _FINAL.match(version):
        return match.group(1)
    if match := _PEP.match(version):
        base, label, number = match.groups()
        return f"{base}-{_LABEL[label]}.{number}"
    if _DISPLAY.match(version):
        return version
    raise ValueError(f"unsupported version: {version}")


def display(version: str) -> str:
    """The spelling used in tags, the Android app and docs/releases."""
    return canonical(version)
