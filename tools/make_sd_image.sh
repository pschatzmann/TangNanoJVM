#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# Copyright 2026 Phil Schatzmann
# Build a FAT32 SD card image for TangNanoJVM (simulation with
# sim/sd_model.v, or `dd` to a real card).
#
# Layout like a real card: MBR with one partition (type 0x0C, FAT32 LBA)
# starting at sector 2048, FAT32 inside it. Long file names and nested
# directories are written by mtools.
#
# usage: make_sd_image.sh [-s size_mb] [-c cluster_sectors] image.img [src[:dest]]...
#   src        file to copy; dest is the path on the card (default: /basename)
#   dest       may contain directories (created as needed) and long names
#   example:   make_sd_image.sh sd.img build/Hello.class:/classes/com/example/Hello.class \
#                                   BOOT.CFG:/BOOT.CFG
#
# Needs dosfstools (mkfs.vfat) and mtools (mmd, mcopy). Without them it
# stops with a message (a pure-Python fallback is not implemented yet).
set -euo pipefail

SIZE_MB=40          # FAT32 needs >= 65525 clusters: 33 MB at 512 B clusters
CLUSTER=1           # sectors per cluster (small clusters exercise the FAT chain code)
while getopts "s:c:" opt; do
    case $opt in
        s) SIZE_MB=$OPTARG ;;
        c) CLUSTER=$OPTARG ;;
        *) sed -n '2,20p' "$0"; exit 2 ;;
    esac
done
shift $((OPTIND - 1))
[ $# -ge 1 ] || { sed -n '5,18p' "$0"; exit 2; }
IMG=$1; shift

for t in mkfs.vfat mmd mcopy sfdisk; do
    command -v "$t" >/dev/null || { echo "make_sd_image: $t not found (install dosfstools, mtools, util-linux)"; exit 1; }
done

PART_START=2048
TOTAL=$((SIZE_MB * 2048))                 # sectors
PART_SECTORS=$((TOTAL - PART_START))

rm -f "$IMG"
truncate -s $((TOTAL * 512)) "$IMG"
echo "start=$PART_START, size=$PART_SECTORS, type=c" | sfdisk -q --label dos "$IMG"
mkfs.vfat -F 32 -s "$CLUSTER" -n TANGNANOJVM --offset=$PART_START "$IMG" $((PART_SECTORS / 2)) >/dev/null

export MTOOLS_SKIP_CHECK=1
M="$IMG@@$((PART_START * 512))"
for spec in "$@"; do
    src=${spec%%:*}
    if [ "$src" = "$spec" ]; then dest=/$(basename "$src"); else dest=${spec#*:}; fi
    dir=$(dirname "$dest")
    # create parent directories one level at a time
    path=""
    IFS=/ read -ra parts <<< "${dir#/}"
    for p in "${parts[@]}"; do
        [ -n "$p" ] || continue
        path="$path/$p"
        mmd -i "$M" "::$path" 2>/dev/null || true
    done
    mcopy -o -i "$M" "$src" "::$dest"
done
echo "make_sd_image: $IMG (${SIZE_MB} MB, FAT32 at sector $PART_START, $# files)"
