"""Read only. Report locations, never matched values. Run from the repository root."""
import argparse
import re
import subprocess
import sys
from pathlib import Path
from zipfile import ZipFile

KEY = re.compile(rb"(?<![a-zA-Z0-9])sk-[a-zA-Z0-9_-]{16,}")
ASSIGN = re.compile(rb"""(?im)^[ \t]*["']?(?:[\w.-]+\.)?(?:[\w-]+_)?(?:api[-_]?key|password|client[-_]?secret|access[-_]?token)["']?[ \t]*[:=][ \t]*["']?([^\s"'#,]+)""")
PRIVATE = re.compile(rb"-----BEGIN (?:RSA |EC |OPENSSH )?PRIVATE KEY-----")
LOCAL = re.compile(r"(?i)(?:^|/)(?:application(?:-local[^/]*)?\.ya?ml|application-local[^/]*\.properties|\.env(?:\..*)?|[^/]+\.(?:p12|pfx|jks|mv\.db))$")


def inspect(name, data):
    if name.startswith(('config/', '.signaldeck/')) or (LOCAL.search(name) and not name.endswith('.env.example')):
        return 'local file'
    if KEY.search(data) or PRIVATE.search(data):
        return 'credential pattern'
    if name.lower().endswith(('.properties', '.yml', '.yaml', '.env', '.json', '.example')):
        for match in ASSIGN.finditer(data):
            value = match[1]
            if re.fullmatch(rb'\$\{[\w.-]+:?\}', value):
                continue
            if len(value) >= 8 and not value.startswith(b'<'):
                return 'literal credential'
    return None


def git(*args):
    return subprocess.check_output(['git', *args])


def inputs(index, jars):
    if index:
        items = git('ls-files', '-s', '-z').split(b'\0')
        with subprocess.Popen(['git', 'cat-file', '--batch'], stdin=subprocess.PIPE, stdout=subprocess.PIPE) as proc:
            for item in filter(None, items):
                meta, path = item.split(b'\t', 1)
                mode, oid, stage = meta.split()
                if mode == b'160000':
                    continue
                proc.stdin.write(oid + b'\n')
                proc.stdin.flush()
                size = int(proc.stdout.readline().split()[2])
                yield path.decode(), proc.stdout.read(size)
                proc.stdout.read(1)
            proc.stdin.close()
            if proc.wait():
                raise RuntimeError('Cannot read index')
    else:
        for path in filter(None, git('ls-files', '-z', '--cached', '--others', '--exclude-standard').split(b'\0')):
            file = Path(path.decode())
            if file.is_file() and not file.is_symlink():
                yield file.as_posix(), file.read_bytes()
    for jar in jars:
        with ZipFile(jar) as archive:
            for entry in archive.infolist():
                if not entry.is_dir() and not entry.filename.startswith('BOOT-INF/lib/'):
                    yield jar + '!/' + entry.filename, archive.read(entry)


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('--index', action='store_true')
    parser.add_argument('jars', nargs='*')
    args = parser.parse_args()
    failures = 0
    for name, data in inputs(args.index, args.jars):
        issue = inspect(name, data)
        if issue:
            print(f'{name}: {issue}', file=sys.stderr)
            failures += 1
    print(f'Security scan: {failures} finding(s), {len(args.jars)} artifact(s)')
    sys.exit(bool(failures))
