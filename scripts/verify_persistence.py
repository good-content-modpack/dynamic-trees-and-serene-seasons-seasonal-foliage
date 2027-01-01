"""Admit a read stage and verify a new-world, two-process seasonal canopy proof."""
import argparse
import json
import re
from pathlib import Path

EXPECTED_PARENT = Path(__file__).resolve().parents[1] / 'evidence' / 'persistence'
MODES = {'winter', 'partialAutumn', 'earlyBranchDamage', 'partialGrowth'}


def require(condition, message):
    if not condition:
        raise ValueError(message)


def owned_attempt(attempt, expected_parent):
    attempt = attempt.absolute()
    expected_parent = expected_parent.resolve()
    require(attempt.parent == expected_parent and attempt.resolve() == attempt
            and attempt.is_dir() and re.fullmatch(r'[A-Za-z0-9_-]{1,80}', attempt.name),
            'Not an isolated persistence attempt')
    require(not list(attempt.glob('failure-*.json')), 'Native persistence failure receipt exists')
    world = attempt / 'world'
    level = world / 'level.dat'
    require(world.is_dir() and not world.is_symlink() and level.is_file() and not level.is_symlink(),
            'Missing or redirected persistence world')
    return attempt


def read_object(path):
    require(path.is_file() and not path.is_symlink(), f'Missing or redirected {path.name}')
    value = json.loads(path.read_text(encoding='utf-8'))
    require(isinstance(value, dict), f'Invalid {path.name}')
    return value


def verify_receipt(receipt, stage, attempt, baseline):
    require(receipt['schema'] == 'bst.persistence.receipt.v2', f'{stage} receipt schema mismatch')
    require(receipt['status'] == 'PASS' and receipt['stage'] == stage, f'{stage} PASS receipt required')
    require(receipt['attempt'] == attempt.name == baseline['attempt'], 'Persistence attempt mismatch')
    require(isinstance(baseline['worldMarker'], str) and baseline['worldMarker']
            and receipt['worldMarker'] == baseline['worldMarker'], 'Persistence world marker mismatch')
    require(receipt['rootState'] == baseline['rootState'], 'Persistence root changed')
    require(receipt.get('mode', 'winter') == baseline['mode'], f'{stage} receipt mode mismatch')
    require(type(receipt['pid']) is int and receipt['pid'] > 0 and type(receipt['vmStart']) is int
            and receipt['vmStart'] > 0, f'{stage} lacks a JVM identity')


def verify_write(attempt, expected_mode=None):
    baseline = read_object(attempt / 'baseline.json')
    write = read_object(attempt / 'success-write.json')
    require(baseline['schema'] == 'bst.persistence.v2', 'Baseline schema mismatch')
    mode = baseline['mode']
    require(mode in MODES and (expected_mode is None or expected_mode == mode), 'Read mode differs from write baseline mode')
    verify_receipt(write, 'write', attempt, baseline)
    require(len(baseline['leaves']) >= 20 and len(baseline['branches']) >= 5, 'Incomplete canopy baseline')
    require(write['leaves'] == len(baseline['savedLeaves']), 'Saved canopy count differs from write receipt')
    if mode == 'partialGrowth':
        require(type(baseline['growthIdentity']) is int and baseline['savedLeaves'] == baseline['leaves'],
                'Expected a partial growth interval and intact summer canopy')
    elif mode == 'partialAutumn':
        require(0 < write['leaves'] < len(baseline['leaves']), 'Expected an intermediate autumn canopy')
    else:
        require(write['leaves'] == 0, 'Expected a bare saved canopy')
    require((write['pid'], write['vmStart']) == (baseline['writePid'], baseline['writeVmStart']), 'Write JVM identity mismatch')
    require(write['wood'] == baseline['branches'], 'Write wood differs from baseline')
    if mode == 'earlyBranchDamage':
        require({'pos': baseline['damageBranch'], 'state': baseline['damageBranchState']} in write['wood'],
                'Missing original branch targeted by early damage')
    return baseline, write


def claim_read(attempt, mode, expected_parent=EXPECTED_PARENT):
    attempt = owned_attempt(attempt, expected_parent)
    require(mode in MODES, 'Invalid persistence read mode')
    require(not (attempt / 'success-read.json').exists() and not (attempt / 'success-read.json').is_symlink(),
            'Read success already exists')
    verify_write(attempt, mode)
    # Atomic exclusive create: validation failures cannot consume an attempt and competing readers cannot both launch.
    with (attempt / 'read-started.marker').open('x', encoding='utf-8') as marker:
        marker.write('Two-process read stage started\n')


def verify_completed(attempt, expected_parent=EXPECTED_PARENT):
    attempt = owned_attempt(attempt, expected_parent)
    baseline, write = verify_write(attempt)
    read = read_object(attempt / 'success-read.json')
    verify_receipt(read, 'read', attempt, baseline)
    require((write['pid'], write['vmStart']) != (read['pid'], read['vmStart']), 'Same JVM is not a restart')
    require(read['serverTick'] > write['serverTick'], 'Saved world time did not advance')
    expected = write['wood'].copy()
    if baseline['mode'] == 'earlyBranchDamage':
        expected.remove({'pos': baseline['damageBranch'], 'state': baseline['damageBranchState']})
    require(read['wood'] == expected and read['leaves'] * 2 >= len(baseline['leaves']), 'Invalid restored canopy or wood')
    require(not (attempt / 'world/data/seasonal_foliage_tickets.dat').exists(), 'Unexpected legacy ticket file')
    return baseline['mode'], read['leaves']


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('attempt', type=Path)
    parser.add_argument('--claim-read', choices=sorted(MODES))
    args = parser.parse_args()
    if args.claim_read is not None:
        claim_read(args.attempt, args.claim_read)
    else:
        mode, leaves = verify_completed(args.attempt)
        print(f'Native two-process persistence PASS: {args.attempt.name}, mode={mode}, {leaves} leaves')
