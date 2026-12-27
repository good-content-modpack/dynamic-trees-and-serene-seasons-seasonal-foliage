"""Fail closed on unusable shipping artifacts; does not claim gameplay qualification."""
import hashlib
import json
import re
import sys
import zipfile
from pathlib import Path

from source_identity import metadata

CONFIG = 'seasonal_foliage.mixins.json'
REFMAP = 'seasonal_foliage.refmap.json'
PREFIX = 'com/goodcontent/seasonalfoliage/mixin/'
REQUIRED = {'META-INF/MANIFEST.MF', 'META-INF/mods.toml', 'META-INF/better-content-source.properties',
            CONFIG, REFMAP, 'com/goodcontent/seasonalfoliage/BetterSeasonalTrees.class'}
# Required remapped access/entry points from the pinned Forge compiler refmap.
BIRTH_DESCRIPTOR = '(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/level/chunk/ProtoChunk;Lnet/minecraft/world/level/chunk/LevelChunk$PostLoadProcessor;)V'
WRITE_DESCRIPTOR = '(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;II)Z'
PARTICLE_DESCRIPTOR = '(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/util/RandomSource;Lnet/minecraft/core/particles/ParticleOptions;)V'
REMOVAL_DESCRIPTOR = '(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Z)V'
EXPECTED_MAPPINGS = {
    'LevelChunkBirthPromotionMixin': ('<init>' + BIRTH_DESCRIPTOR,
                                     'Lnet/minecraft/world/level/chunk/LevelChunk;<init>' + BIRTH_DESCRIPTOR),
    'WorldGenLeafWritesMixin': ('setBlock' + WRITE_DESCRIPTOR,
                                'Lnet/minecraft/server/level/WorldGenRegion;m_6933_' + WRITE_DESCRIPTOR),
    'ChunkMapReadAccess': ('getVisibleChunkIfPresent', 'm_140327_(J)Lnet/minecraft/server/level/ChunkHolder;'),
    'RootRemovalMixin': ('onRemove', 'Lnet/minecraft/world/level/block/state/BlockBehaviour;m_6810_' + REMOVAL_DESCRIPTOR),
    'client/NativeCherryParticlesMixin': ('Lnet/minecraft/util/ParticleUtils;spawnParticleBelow' + PARTICLE_DESCRIPTOR,
                                         'Lnet/minecraft/util/ParticleUtils;m_272037_' + PARTICLE_DESCRIPTOR),
}


def manifest_main(raw):
    fields = {}
    current = None
    for line in re.split(r'\r\n|\n|\r', raw.decode('utf-8')):
        if not line:
            break
        if line.startswith(' '):
            if current is None:
                raise ValueError('Invalid manifest continuation')
            fields[current] += line[1:]
            continue
        name, separator, value = line.partition(': ')
        current = name.lower()
        if not separator or not name or current in fields:
            raise ValueError('Invalid or repeated main manifest attribute')
        fields[current] = value
    return fields


def verify_refmap(raw):
    refmap = json.loads(raw)
    if not isinstance(refmap, dict) or not isinstance(refmap.get('data'), dict):
        raise ValueError('Invalid refmap object or data groups')
    groups = [refmap.get('mappings'), refmap['data'].get('searge')]
    for group in groups:
        if not isinstance(group, dict) or any(
                not isinstance(owner, str) or not owner or not isinstance(rows, dict) or not rows
                or any(not isinstance(source, str) or not source or not isinstance(target, str) or not target
                       for source, target in rows.items()) for owner, rows in group.items()):
            raise ValueError('Invalid refmap mapping group')
        for name, (source, target) in EXPECTED_MAPPINGS.items():
            if group.get(PREFIX + name, {}).get(source) != target:
                raise ValueError(f'Missing or wrong remapped selector: {name} {source}')


def verify_archive(jar, expected_identity):
    names = set(jar.namelist())
    if not REQUIRED <= names:
        raise ValueError(f'Missing runtime files: {REQUIRED - names}')
    if any(any(part in name for part in ('/gametest/', '/nativefixture/', '/harness/', '/persistence/',
                                         'gameteststructures/')) for name in names):
        raise ValueError('Fixture code leaked into runtime JAR')
    if jar.read('META-INF/better-content-source.properties').decode() != expected_identity:
        raise ValueError('Source identity differs from current pack-compatible fingerprint')
    manifest = manifest_main(jar.read('META-INF/MANIFEST.MF'))
    if CONFIG not in {entry.strip() for entry in manifest.get('mixinconfigs', '').split(',')}:
        raise ValueError(f'Missing main manifest MixinConfigs registration for {CONFIG}')
    verify_refmap(jar.read(REFMAP))


if __name__ == '__main__':
    path = Path(sys.argv[1])
    with zipfile.ZipFile(path) as archive:
        verify_archive(archive, metadata())
    print(f'Runtime packaging PASS: {path.name} sha256={hashlib.sha256(path.read_bytes()).hexdigest()}')
