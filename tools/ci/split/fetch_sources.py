#!/usr/bin/env python3
"""Fetch the sources of a LineageOS manifest without a repo client: one commit per project, no git objects kept.

  fetch_sources.py <branch> <folder> <lock file> [<only this path>...]

The first run writes the commit of every project in the lock file. The next runs read it: all the parts of a build
have the same sources. Every file gets the same old date. For ninja, a source is then older than the outputs of an
earlier part, and nothing is built twice.
"""
import json
import os
import shutil
import subprocess
import sys
import time
import urllib.parse
import urllib.request
import xml.etree.ElementTree as ET
from concurrent.futures import ThreadPoolExecutor, as_completed

RAW = "https://raw.githubusercontent.com/LineageOS/android"
DATE = 1700000000
SKIP = {"notdefault", "darwin", "platform-darwin", "mips"}


def manifest(branch, lock):
    """Manifest files, from the lock file when there is one."""
    files = lock.setdefault("manifest", {})
    rev = lock.get("manifest_commit")
    if not rev:
        out = subprocess.run(["git", "ls-remote", "https://github.com/LineageOS/android.git", f"refs/heads/{branch}"],
                             check=True, capture_output=True, text=True).stdout
        rev = lock["manifest_commit"] = out.split()[0]
    todo, remotes, default, projects = ["default.xml"], {}, None, {}
    while todo:
        name = todo.pop(0)
        if name not in files:
            with urllib.request.urlopen(f"{RAW}/{rev}/{name}", timeout=60) as r:
                files[name] = r.read().decode()
        for e in ET.fromstring(files[name]):
            if e.tag == "include":
                todo.append(e.get("name"))
            elif e.tag == "remote":
                remotes[e.get("name")] = e
            elif e.tag == "default":
                default = e
            elif e.tag == "project":
                projects[e.get("path") or e.get("name")] = e
            elif e.tag == "remove-project":
                gone = [p for p, x in projects.items() if x.get("name") == e.get("name")]
                for p in gone:
                    del projects[p]
    wanted = {}
    for path, e in projects.items():
        if SKIP & set((e.get("groups") or "").replace(" ", ",").split(",")):
            continue
        remote = remotes[e.get("remote") or default.get("remote")]
        base = remote.get("fetch")
        base = "https://github.com" if base == ".." else base.rstrip("/")
        links = [(c.tag, c.get("src"), c.get("dest")) for c in e if c.tag in ("linkfile", "copyfile")]
        rev = e.get("revision") or remote.get("revision") or default.get("revision")
        wanted[path] = (f"{base}/{e.get('name')}", rev, links)
    return wanted


def git(folder, *args, timeout=2400):
    r = subprocess.run(["git", "-C", folder, *args], capture_output=True, text=True, timeout=timeout)
    if r.returncode:
        raise RuntimeError(f"git {args[0]}: {r.stderr.strip()[-300:]}")
    return r.stdout


def old_dates(folder):
    size = 0
    for d, _, names in os.walk(folder, topdown=False):
        for n in names:
            f = os.path.join(d, n)
            size += os.lstat(f).st_size
            os.utime(f, (DATE, DATE), follow_symlinks=False)
        for n in os.listdir(d):
            f = os.path.join(d, n)
            if os.path.islink(f):
                os.utime(f, (DATE, DATE), follow_symlinks=False)
        os.utime(d, (DATE, DATE))
    return size


def fetch(top, path, url, rev):
    folder = os.path.join(top, path)
    tmp = os.path.join(top, ".fetch", path.replace("/", "_"))
    for attempt in range(6):
        shutil.rmtree(tmp, ignore_errors=True)
        os.makedirs(tmp)
        try:
            git(tmp, "init", "-q")
            git(tmp, "remote", "add", "origin", url)
            git(tmp, "fetch", "-q", "--no-tags", "--depth=1", "origin", rev)
            commit = git(tmp, "rev-parse", "FETCH_HEAD^{commit}").strip()
            git(tmp, "checkout", "-q", "--detach", commit)
            break
        except (RuntimeError, subprocess.TimeoutExpired) as e:
            if attempt == 5:
                raise RuntimeError(f"{path}: {e}")
            time.sleep(15 * 2 ** attempt)
    shutil.rmtree(os.path.join(tmp, ".git"))
    size = old_dates(tmp)
    return commit, size, tmp, folder


def main():
    branch, top, lock_path, only = sys.argv[1], os.path.abspath(sys.argv[2]), sys.argv[3], set(sys.argv[4:])
    lock = {}
    if os.path.exists(lock_path):
        with open(lock_path) as f:
            lock = json.load(f)
        if lock["branch"] != branch:
            sys.exit(f"the lock file is for {lock['branch']}")
    lock["branch"] = branch
    wanted = manifest(branch, lock)
    if only:
        wanted = {p: v for p, v in wanted.items() if p in only}
    commits = lock.setdefault("commits", {})
    os.makedirs(top, exist_ok=True)
    start, sizes, done, errors = time.time(), {}, [], []
    with ThreadPoolExecutor(int(os.environ.get("FETCH_JOBS", "12"))) as pool:
        jobs = {pool.submit(fetch, top, p, url, commits.get(p, rev)): p for p, (url, rev, _) in wanted.items()}
        for job in as_completed(jobs):
            p = jobs[job]
            try:
                commit, sizes[p], tmp, folder = job.result()
            except Exception as e:
                errors.append(str(e))
                print(f"::error::{e}", flush=True)
                if len(errors) > 5:
                    pool.shutdown(cancel_futures=True)
                    break
                continue
            commits[p] = commit
            done.append((p, tmp, folder))
            if len(done) % 100 == 0:
                free = shutil.disk_usage(top).free / 1e9
                print(f"{len(done)}/{len(wanted)} projects, {time.time() - start:.0f} s, {free:.0f} GB free", flush=True)
    if errors:
        sys.exit(1)
    # A project can be in the folder of another one: parents first
    for p, tmp, folder in sorted(done):
        if os.path.isdir(folder):
            for n in os.listdir(tmp):
                os.rename(os.path.join(tmp, n), os.path.join(folder, n))
        else:
            os.makedirs(os.path.dirname(folder), exist_ok=True)
            os.rename(tmp, folder)
    shutil.rmtree(os.path.join(top, ".fetch"))
    for p, _, folder in done:
        for kind, src, dest in wanted[p][2]:
            source, target = os.path.join(folder, src), os.path.join(top, dest)
            os.makedirs(os.path.dirname(target), exist_ok=True)
            if os.path.lexists(target):
                os.remove(target)
            if kind == "linkfile":
                os.symlink(os.path.relpath(source, os.path.dirname(target)), target)
            else:
                shutil.copy2(source, target)
            os.utime(target, (DATE, DATE), follow_symlinks=False)
    # The moves above changed the dates of the folders that hold projects
    for p in {q for p in wanted for q in parents(p)} | {""}:
        os.utime(os.path.join(top, p), (DATE, DATE))
    with open(lock_path, "w") as f:
        json.dump(lock, f, indent=1, sort_keys=True)
    repo_client(top, wanted, commits)
    print(f"{len(done)} projects, {sum(sizes.values()) / 1e9:.1f} GB, {time.time() - start:.0f} s. Largest:")
    for p in sorted(sizes, key=sizes.get, reverse=True)[:25]:
        print(f"  {sizes[p] / 1e9:6.2f} GB  {p}")


def repo_client(top, wanted, commits):
    """LineageOS puts the commits of its sources in the system image. The build asks the repo client for them:
    "python3 .repo/repo/repo manifest -o - -r". There is no client here, this one gives the commits of the lock file."""
    manifest_element, remotes = ET.Element("manifest"), {}
    for url, _, _ in wanted.values():
        host = "/".join(url.split("/")[:3])
        if host not in remotes:
            remotes[host] = urllib.parse.urlparse(host).hostname
            ET.SubElement(manifest_element, "remote", name=remotes[host], fetch=host)
    for path, (url, _, _) in sorted(wanted.items()):
        host = "/".join(url.split("/")[:3])
        ET.SubElement(manifest_element, "project", path=path, name=url[len(host) + 1:], remote=remotes[host],
                      revision=commits[path])
    ET.indent(manifest_element)
    folder = os.path.join(top, ".repo", "repo")
    os.makedirs(folder, exist_ok=True)
    ET.ElementTree(manifest_element).write(os.path.join(top, ".repo", "manifest.xml"), "UTF-8", xml_declaration=True)
    with open(os.path.join(folder, "repo"), "w") as f:
        f.write("import os\n"
                "import sys\n\n"
                "if sys.argv[1:] != ['manifest', '-o', '-', '-r']:\n"
                "    sys.exit('only \"manifest -o - -r\" works here')\n"
                "with open(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'manifest.xml')) as f:\n"
                "    print(f.read())\n")
    # The new folder changed the date of the top one
    os.utime(top, (DATE, DATE))


def parents(path):
    parts = path.split("/")
    return ["/".join(parts[:i]) for i in range(1, len(parts) + 1)]


if __name__ == "__main__":
    main()
