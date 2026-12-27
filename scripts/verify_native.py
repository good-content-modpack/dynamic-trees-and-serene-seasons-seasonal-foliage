"""Native logs must report a completed nonempty suite without failures."""
import re
import sys
from pathlib import Path


def verify_log(text, expected=None):
    finished = re.findall(r'(\d+) (?:tests done|GAME TESTS COMPLETE)', text, re.I)
    if not finished or int(finished[-1]) <= 0:
        raise ValueError('No completed nonempty native GameTest suite')
    count = int(finished[-1])
    if expected is not None and count != expected:
        raise ValueError('Native suite count differs from required fixture inventory')
    if not re.search(r'All (?:\d+ )?required tests passed', text):
        raise ValueError('Missing required-test success summary')
    if re.search(r'\b[1-9]\d* (?:required |optional )?tests? failed\b', text, re.I):
        raise ValueError('Native test failure')
    if re.search(r'Mixin apply.*failed|InjectionError|InvalidMixinException|Exception in server tick loop', text):
        raise ValueError('Runtime integration failed')
    return count


if __name__ == '__main__':
    path = Path(sys.argv[1])
    count = verify_log(path.read_text(errors='replace'), int(sys.argv[2]) if len(sys.argv) > 2 else None)
    print(f'Native suite PASS: {count} tests; {path}')
