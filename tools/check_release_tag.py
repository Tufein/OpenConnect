"""Decide which tag a release workflow run publishes.

A push to ``main`` releases ``v<version>`` from pyproject.toml when that
tag/release does not exist yet, and skips the rest of the workflow when it
does. A tag push and a manual dispatch always release their tag: the person
(or the tag) already said so, so no existence check is needed there.

Run by the ``detect`` job in .github/workflows/release.yml. The decision is
written to ``$GITHUB_OUTPUT`` as ``tag`` and ``should_release``.
"""

from __future__ import annotations

import importlib.util
import os
import subprocess
import tomllib
from pathlib import Path


def _load_version_check():
    spec = importlib.util.spec_from_file_location(
        "version_check_tool", Path(__file__).resolve().with_name("version_check.py")
    )
    if spec is None or spec.loader is None:
        raise RuntimeError("cannot load tools/version_check.py")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


_version_check = _load_version_check()


def decide(event_name, ref_type, ref_name, input_tag, version, exists):
    """Return ``(tag, should_release)`` for this workflow event.

    ``exists`` is only consulted for a push to main: a manually dispatched or
    tagged release is explicit, so it is never second-guessed.
    """
    if event_name == "workflow_dispatch":
        if not input_tag:
            raise ValueError("workflow_dispatch requires a tag input")
        return input_tag, True
    if event_name == "push" and ref_type == "tag":
        if not ref_name:
            raise ValueError("a tag push requires a ref name")
        return ref_name, True
    if event_name == "push" and ref_type == "branch" and ref_name == "main":
        if not version:
            raise ValueError("a push to main requires the pyproject.toml version")
        tag = f"v{_version_check.display(version)}"
        return tag, not exists(tag)
    raise ValueError(
        f"unsupported release event: event_name={event_name!r} "
        f"ref_type={ref_type!r} ref_name={ref_name!r}"
    )


def tag_or_release_exists(tag, repo, run=subprocess.run):
    """True when the tag ref or a release for it already exists.

    A draft release candidate can exist without a tag ref yet, so the release
    endpoint is asked as well. Anything other than a 404 fails closed: not
    knowing is not a reason to publish (or to skip a release) blindly.
    """
    for endpoint in (
        f"repos/{repo}/git/ref/tags/{tag}",
        f"repos/{repo}/releases/tags/{tag}",
    ):
        result = run(["gh", "api", endpoint], capture_output=True, text=True, check=False)
        if result.returncode == 0:
            return True
        stderr = getattr(result, "stderr", "") or ""
        if "404" in stderr:
            continue
        raise RuntimeError(f"gh api {endpoint} failed ({result.returncode}): {stderr.strip()}")
    return False


def _read_version(root: Path) -> str:
    try:
        with open(root / "pyproject.toml", "rb") as handle:
            data = tomllib.load(handle)
        return str(data["project"]["version"])
    except (OSError, KeyError, TypeError, tomllib.TOMLDecodeError) as err:
        raise ValueError(f"cannot read the version from pyproject.toml: {err}") from err


def main() -> int:
    event_name = os.environ.get("EVENT_NAME", "")
    ref_type = os.environ.get("REF_TYPE", "")
    ref_name = os.environ.get("REF_NAME", "")
    input_tag = os.environ.get("INPUT_TAG", "")
    repo = os.environ.get("GITHUB_REPOSITORY", "")
    root = Path(__file__).resolve().parents[1]
    try:
        # The version is only needed (and only read) for a push to a branch:
        # a tag push and a manual dispatch already carry their tag.
        version = None
        if event_name == "push" and ref_type == "branch":
            version = _read_version(root)
        tag, should_release = decide(
            event_name,
            ref_type,
            ref_name,
            input_tag,
            version,
            lambda candidate: tag_or_release_exists(candidate, repo),
        )
        if (
            event_name == "push"
            and ref_type == "branch"
            and ref_name == "main"
            and should_release
            and not (root / "docs" / "releases" / f"{tag}.md").is_file()
        ):
            # Fail here, in seconds, instead of after the expensive Android
            # build: every release carries its own changelog entry.
            raise SystemExit(f"docs/releases/{tag}.md is missing; cannot release {tag}")
    except (ValueError, RuntimeError) as err:
        raise SystemExit(str(err)) from err

    text = f"tag={tag}\nshould_release={'true' if should_release else 'false'}\n"
    output_path = os.environ.get("GITHUB_OUTPUT", "")
    if output_path:
        with open(output_path, "a", encoding="utf-8") as handle:
            handle.write(text)
    else:
        print(text, end="")
    print(f"check_release_tag: tag={tag} should_release={'true' if should_release else 'false'}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
