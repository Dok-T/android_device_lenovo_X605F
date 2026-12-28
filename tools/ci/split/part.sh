#!/usr/bin/env bash
# One part of an Android build that is longer than a GitHub job (6 hours).
#
#   part.sh packages | disk | restore | sources | build | save
#
# A part gives the out folder to the next one, with the dates of its files. The sources are fetched again at the same
# commits, with an old date (fetch_sources.py), so ninja goes on where the last part stopped.
# Everything is in SPLIT_ROOT, a compressed btrfs volume. The path is the same in every part: ninja compares commands.
set -euo pipefail
here=$(dirname "$(realpath "$0")")
ROOT=${SPLIT_ROOT:-/mnt/split}
LOG=${SPLIT_LOG:-$HOME/split-log}
PIECES=8 # upload steps in .github/actions/split-part
CG=${SPLIT_CGROUP:-/sys/fs/cgroup}
mkdir -p "$LOG"

room() { df -h "$ROOT" / | sort -u; free -m; }

# The runners of GitHub are thrown away after the job. Nothing is deleted on any other computer.
hosted() { [ "${GITHUB_ACTIONS:-}" = true ] && [ "${RUNNER_ENVIRONMENT:-}" = github-hosted ]; }

drop() {
	hosted || { echo "not a GitHub runner, kept: $*"; return 0; }
	printf '%s\n' "$@" | sudo xargs -P 8 -n 1 rm -rf --one-file-system
}

packages() {
	sudo apt-get update -qq
	sudo apt-get install -y -qq bc bison btrfs-progs build-essential curl flex fontconfig g++-multilib gcc-multilib git \
		git-lfs gnupg gperf lib32readline-dev lib32z1-dev libelf-dev libssl-dev libxml2-utils lz4 lzop patchelf rsync unzip \
		xsltproc zip zlib1g-dev zstd > /dev/null
	# Some projects, such as the web view, keep their large files there
	git lfs install --skip-repo
}

volume() {
	sudo fallocate -l "$2M" "$1"
	sudo losetup --show -f --direct-io=on "$1" 2>/dev/null || sudo losetup --show -f "$1"
}

avail() { df --output=avail -B1M "$1" | tail -1 | tr -d ' '; }

# Compressed memory first. The analysis of Android 14 alone needs about 30 GB: 15 minutes with zram, 2 hours with a disk,
# https://dev.to/merinorus/building-android-roms-on-limited-ram-zram-vs-zswap-comparison-42jd
swap() {
	local i dev='' size=${SPLIT_SWAP:-20G} file=${SPLIT_SWAPFILE:-/swap.split}
	sudo swapoff -a
	drop /swapfile /mnt/swapfile
	if ! sudo modprobe zram 2>/dev/null && [ ! -e /sys/class/zram-control ]; then
		sudo apt-get install -y -qq "linux-modules-extra-$(uname -r)" > /dev/null || true
		sudo modprobe zram || true
	fi
	for i in zstd lz4 lzo-rle; do
		dev=$(sudo zramctl --find --size "${SPLIT_ZRAM:-40G}" --algorithm $i) && [ -b "$dev" ] && break
		dev=''
	done
	if [ -n "$dev" ]; then
		zramctl "$dev"
		sudo mkswap "$dev" > /dev/null
		sudo swapon -p 100 "$dev"
	else
		echo "::warning::no zram, compressed cache in front of a larger swap file"
		size=${SPLIT_SWAP:-40G}
		for i in compressor=zstd max_pool_percent=60 enabled=Y; do
			echo "${i#*=}" | sudo tee "/sys/module/zswap/parameters/${i%%=*}" > /dev/null || true
		done
	fi
	sudo fallocate -l "$size" "$file"
	sudo chmod 600 "$file"
	sudo mkswap "$file" > /dev/null
	sudo swapon -p 1 "$file"
	sudo sysctl -q -w vm.swappiness=100 vm.page-cluster=0
	# Swap earlier: zram itself needs free memory to store the pages. soong_build was killed at 13 GB with 57 GB of swap free.
	sudo sysctl -q -w vm.watermark_scale_factor=300 vm.min_free_kbytes=262144 || true
	swapon --show
}

put() { echo "$2" | sudo tee "$1" > /dev/null || echo "::warning::$1 not set"; }

# Without memory, processor or disk time left, the runner loses GitHub and the job ends without a log. The build goes in a
# group of its own that comes last, and 1 GB stays for the rest of the machine.
fence() {
	local path
	[ -f "$CG/cgroup.controllers" ] || { echo "no control groups"; return 0; }
	put "$CG/cgroup.subtree_control" "+memory +cpu +io"
	path=$(sed -n 's/^0:://p' /proc/self/cgroup)
	while [ -n "${path%/}" ]; do
		put "$CG$path/memory.min" 1G
		path=${path%/*}
	done
	sudo mkdir -p "$CG/android-build"
	put "$CG/android-build/cpu.weight" 10
	put "$CG/android-build/io.weight" 10
	grep -H . "$CG/android-build/"{cpu.weight,io.weight} 2>/dev/null || true
}

disk() {
	hosted || { echo "::error::this step only runs on a GitHub runner"; return 1; }
	df -h
	sudo systemctl stop docker containerd 2>/dev/null || true
	drop /usr/share/dotnet /usr/local/lib/android /opt/ghc /opt/hostedtoolcache /usr/local/share/boost /usr/share/swift \
		/usr/local/.ghcup /usr/local/share/powershell /usr/local/share/chromium /usr/local/lib/node_modules /opt/microsoft \
		/opt/google /usr/lib/jvm /opt/az /usr/local/share/vcpkg /usr/share/miniconda /usr/local/aws-cli \
		/usr/local/aws-sam-cli /usr/share/kotlinc /opt/pipx /usr/local/n /usr/share/sbt /usr/lib/google-cloud-sdk \
		/usr/local/julia* /usr/share/gradle-* /usr/share/apache-maven-* /usr/lib/firefox \
		/var/lib/docker /var/lib/containerd /home/runner/.rustup /home/runner/.cargo
	{ swap; fence; } 2>&1 | tee "$LOG/setup.txt"
	local devices=()
	# Some runners have a second disk there
	if mountpoint -q /mnt && [ "$(avail /mnt)" -gt 10240 ]; then
		devices+=("$(volume /mnt/volume.split $(($(avail /mnt) - 1024)))")
	fi
	devices+=("$(volume /volume.split $(($(avail /) - 5120)))")
	sudo mkfs.btrfs -q -f -m single -d single "${devices[@]}"
	sudo mkdir -p "$ROOT"
	sudo mount -o noatime,compress-force=zstd:1,commit=120 "${devices[0]}" "$ROOT"
	sudo chown "$(id -u):$(id -g)" "$ROOT"
	# nsjail, the sandbox of the Android build
	sudo sysctl -q -w kernel.apparmor_restrict_unprivileged_userns=0 || true
	sudo sysctl -q -w vm.overcommit_memory=1
	room | tee -a "$LOG/setup.txt"
}

restore() {
	ls -l "$ROOT/pack"
	find "$ROOT/pack" -type f -name '*.state.*' | sort | xargs cat | zstd -dcq -T0 | tar -xpf - -C "$ROOT"
	drop "$ROOT/pack"
	room
}

# soong_build keeps the dependencies of the whole tree in memory. Its garbage is collected at +50 %, not +100 %. Go reads
# that from the environment, which soong_ui empties. Same old date as the other sources.
less_garbage() {
	local file=$1/build/soong/ui/build/soong.go date
	date=$(stat -c %Y "$file")
	# shellcheck disable=SC2016
	sed -i 's/^\tinvocationEnv := make(map\[string\]string)$/&\n\tinvocationEnv["GOGC"] = "50"/' "$file"
	grep -q '"GOGC"' "$file" || echo "::warning::GOGC not set, soong.go has changed"
	touch -d "@$date" "$file" "${file%/*}"
}

# Without debug data (CLANG_DEFAULT_DEBUG_LEVEL), clang writes no call frame data for 32-bit ARM and refuses this line of
# bionic: "this directive must appear between .cfi_startproc and .cfi_endproc". It has no effect there without that data.
no_frame_data() {
	local file=$1/bionic/libc/platform/bionic/macros.h date
	date=$(stat -c %Y "$file")
	sed -i 's/^#define BIONIC_STOP_UNWIND asm volatile("\.cfi_undefined r14")$/#define BIONIC_STOP_UNWIND asm volatile("")/' "$file"
	! grep -q 'cfi_undefined r14' "$file" || echo "::warning::macros.h has changed, 32-bit bionic will not compile"
	touch -d "@$date" "$file" "${file%/*}"
}

# The device tree of this checkout, the 4.19 kernel image of its CI and the source of that image, for the kernel headers.
# No Lenovo or Qualcomm file: the state and the logs of these jobs are public.
# The files get the date of the commit: a state from an older commit then builds again what uses them. The patches of the
# Android sources have their own dates.
device() {
	local src=$1 top tree kernel date
	top=$(git -C "$here" rev-parse --show-toplevel)
	date=$(git -C "$top" log -1 --format=%ct)
	tree=$src/$SPLIT_DEVICE
	kernel=$src/$(sed -n 's/^TARGET_KERNEL_SOURCE := //p' "$top/BoardConfig.mk")
	mkdir -p "$tree" "$kernel"
	git -C "$top" archive HEAD | tar -xf - -C "$tree"
	# All the parts of a run have the same kernel. The state of an older run has an older one, that is not published any more.
	[ "${SPLIT_FROM_RUN:-}" = "${GITHUB_RUN_ID:-}" ] || rm -f "$ROOT/kernel"
	# shellcheck disable=SC2046
	bash "$tree/tools/fetch-kernel-4.19.sh" $(cat "$ROOT/kernel" 2>/dev/null) | tee "$LOG/kernel.txt"
	if [ "${SPLIT_BRINGUP:-}" = true ]; then
		sed -i 's/^X605F_BRINGUP := false$/X605F_BRINGUP := true/' "$tree"/lineage_*.mk
		grep -qx 'X605F_BRINGUP := true' "$tree"/lineage_*.mk
	fi
	# Applications of their own projects, public releases
	bash "$tree/tools/fetch-viper.sh"
	bash "$tree/tools/fetch-ksu-next.sh"
	sed -n 's/^commit=//p' "$tree/prebuilt/kernel-4.19/release.txt" > "$ROOT/kernel"
	git -C "$kernel" init -q
	git -C "$kernel" fetch -q --no-tags --depth=1 https://github.com/Dok-T/android_kernel_lenovo_X605F.git "$(cat "$ROOT/kernel")"
	git -C "$kernel" checkout -q --detach FETCH_HEAD
	rm -rf "$kernel/.git"
	find "$kernel" -exec touch -h -d @1700000000 {} +
	find "$tree" -exec touch -h -d "@$date" {} +
	bash "$tree/tools/apply-patches.sh" "$src"
}

# The Lenovo files, for the ROM only. After this the state must not leave the job: see save.
vendor() {
	local tree=$1/vendor/lenovo/X605F
	mkdir -p "$tree"
	git -C "$tree" init -q
	git -C "$tree" fetch -q --no-tags --depth=1 https://github.com/Dok-T/android_vendor_lenovo_X605F.git "$SPLIT_VENDOR"
	git -C "$tree" checkout -q --detach FETCH_HEAD
	test "$(git -C "$tree" rev-parse HEAD)" = "$SPLIT_VENDOR"
	touch "$ROOT/private"
	(cd "$tree" && bash fetch-blobs.sh)
	# The Wi-Fi calibration, that device.mk only takes with the vendor tree. Its files have their own old date.
	bash "$1/$SPLIT_DEVICE/tools/restore-prebuilts.sh"
	touch -d @1700000000 "$1/$SPLIT_DEVICE"/configs/wifi/WCNSS_*
	rm -rf "$tree/.git"
	find "$tree" -exec touch -h -d @1700000000 {} +
}

sources() {
	# The ROM has the date of its own build
	[ -s "$ROOT/date" ] && [ -z "${SPLIT_VENDOR:-}" ] || date +%s > "$ROOT/date"
	python3 "$here/fetch_sources.py" "$SPLIT_BRANCH" "$ROOT/src" "$ROOT/lock.json"
	less_garbage "$ROOT/src"
	no_frame_data "$ROOT/src"
	[ -z "${SPLIT_DEVICE:-}" ] || device "$ROOT/src"
	[ -z "${SPLIT_VENDOR:-}" ] || vendor "$ROOT/src"
	cp "$ROOT/lock.json" "$LOG/"
	room
}

# Who stopped a process: the kernel, or a service such as systemd-oomd
killers() {
	{
		echo "== kernel"
		sudo dmesg -T 2>/dev/null | grep -iE -A 25 'invoked oom-killer|out of memory|oom-kill|killed process|write-error|allocation failure|zram:' | tail -120
		echo "== services"
		sudo journalctl --no-pager -b -n 4000 2>/dev/null | grep -iE 'oom|killed' | tail -40
		echo "== group of the build"
		grep -H . "$CG/android-build/"memory.{events,max,high,peak,swap.max,swap.current} 2>/dev/null
		echo "== swap"
		swapon --show
		zramctl
		cat /proc/pressure/memory
	} > "$LOG/killers.txt" 2>&1 || true
}

progress() { grep -aoE '^\[ *[0-9]+% [0-9]+/[0-9]+' "$LOG/build.log" 2>/dev/null | tail -1 | tr -d '[' || true; }

# One line a minute: free memory, used swap, free disk (MB), % of the last minute when everything waited for memory, largest
# process, progress of the build
watch_build() {
	local i=0 line
	while true; do
		line="$(date +%H:%M) $(awk '/^MemAvailable/ {a=$2} /^SwapTotal/ {t=$2} /^SwapFree/ {f=$2} END {print int(a/1024), int((t-f)/1024)}' /proc/meminfo) $(avail "$ROOT") $(sed -n 's/^full.*avg60=\([0-9]*\).*/\1/p' /proc/pressure/memory 2>/dev/null)% $(ps -eo rss=,comm= --sort=-rss | awk 'NR == 1 {print $2 ":" int($1 / 1024)}' || true) $(progress)"
		echo "$line" >> "$LOG/stats.txt"
		[ $((i % 10)) != 0 ] || echo "$line"
		i=$((i + 1))
		# Not on the output of the step, which would stay open after the build
		sleep 60 > /dev/null 2>&1
	done
}

# Several Java compilers of 4 GB start at once next to ninja, which holds 6 GB: faster than the kernel moves memory to
# zram, and it stopped ninja twice with 50 GB of swap free. memory.high slows the build down and takes its memory back
# before that, and never stops a process: https://docs.kernel.org/admin-guide/cgroup-v2.html
# The rest of the RAM is for the compressed pages, which are not counted in the group.
keep_room() {
	[ -d "$CG/android-build" ] || return 0
	put "$CG/android-build/memory.high" "$1"
}

# When the kernel must still stop something, a compiler and not ninja: -k goes on with the other steps. What ninja starts
# has its score, so it is raised again.
spare_ninja() {
	local pid name want
	while true; do
		while read -r pid; do
			read -r name 2>/dev/null < "/proc/$pid/comm" || continue
			case $name in ninja) want=0 ;; *) want=800 ;; esac
			[ "$(cat "/proc/$pid/oom_score_adj" 2>/dev/null)" = "$want" ] || echo "$want" | sudo tee "/proc/$pid/oom_score_adj" > /dev/null 2>&1 || true
		done < <(cat "$CG/android-build/cgroup.procs" 2>/dev/null)
		sleep 2 > /dev/null 2>&1
	done
}

run_build() {
	[ ! -d "$CG/android-build" ] || put "$CG/android-build/cgroup.procs" "$BASHPID"
	cd "$ROOT/src" || return 1
	if [ -n "${SPLIT_COMMAND:-}" ]; then
		timeout -k 10m -s INT "$1" "$SPLIT_COMMAND" "-j$2" >> "$LOG/build.log" 2>&1
		return
	fi
	export OUT_DIR=$ROOT/out LC_ALL=C BUILD_USERNAME=dokt BUILD_HOSTNAME=github
	BUILD_DATETIME=$(cat "$ROOT/date")
	export BUILD_DATETIME
	# Smaller objects, and dex2oat only for the boot image and system_server
	export CLANG_DEFAULT_DEBUG_LEVEL=debug_level_0 WITH_DEXPREOPT_BOOT_IMG_AND_SYSTEM_SERVER_ONLY=true
	set +eu
	source build/envsetup.sh > /dev/null
	lunch "$SPLIT_LUNCH" >> "$LOG/build.log" 2>&1 || return 1
	# shellcheck disable=SC2086
	timeout -k 10m -s INT "$1" build/soong/soong_ui.bash --make-mode "-j$2" $SPLIT_GOALS >> "$LOG/build.log" 2>&1
}

build() {
	local rc=0 left watcher guard jobs result high=max
	mkdir -p "$ROOT/out"
	# Without memory left, the kernel must stop a compiler, not the runner
	{ echo 800 > /proc/self/oom_score_adj; } 2>/dev/null || true
	touch "$LOG/stats.txt"
	watch_build &
	watcher=$!
	spare_ninja &
	guard=$!
	# The analysis is one process of 30 GB, it passes without a limit
	[ "${SPLIT_GOALS:-}" = nothing ] || high=$(awk '/^MemTotal/ {printf "%d", $2 * 1024 * 0.7}' /proc/meminfo)
	keep_room "$high"
	# Compilers that ran out of memory can pass with two at a time
	# shellcheck disable=SC2086
	for jobs in ${SPLIT_JOBS:-$(nproc) 2 2}; do
		left=$((SPLIT_START + ${SPLIT_MINUTES:-300} * 60 - $(date +%s)))
		[ "$left" -gt 0 ] || { rc=124; break; }
		rc=0
		(run_build "$left" "$jobs") || rc=$?
		case $rc in 0 | 124 | 137) break ;; esac
		echo "build stopped with code $rc (-j$jobs) at $(progress)"
		killers
	done
	kill "$watcher" "$guard" 2>/dev/null || true
	case $rc in
		0) result='done' ;;
		124 | 137) result=next ;;
		*) result=failed ;;
	esac
	echo "result=$result" >> "${GITHUB_OUTPUT:-/dev/stdout}"
	{
		echo "Part ${SPLIT_PART:-?}: $result, code $rc, $(progress), $((($(date +%s) - SPLIT_START) / 60)) min since the start of the job"
		awk '{if (!n++ || $2 < m) m = $2; if ($3 > s) s = $3; if (!d || $4 < d) d = $4} END {if (n) print "Lowest free memory " m " MB, most swap " s + 0 " MB, lowest free disk " d " MB"}' "$LOG/stats.txt"
	} | tee -a "$LOG/summary.txt" "${GITHUB_STEP_SUMMARY:-/dev/null}"
	room
	case $result in
		'done') find "$ROOT/out" -maxdepth 4 -name '*.img' -exec ls -l {} + ;;
		failed) grep -aE -A 30 '^FAILED:|error: |^ninja: |fatal error|Killed' "$LOG/build.log" | tail -80 || true ;;
	esac
}

save() {
	[ ! -e "$ROOT/private" ] || { echo "::error::this state has the Lenovo files, it is not saved"; return 1; }
	drop "$ROOT/src"
	mkdir -p "$ROOT/pack"
	# posix format: dates in nanoseconds, which ninja compares with its log
	local files=(out lock.json date)
	[ ! -f "$ROOT/kernel" ] || files+=(kernel)
	tar --format=posix -C "$ROOT" -cf - "${files[@]}" | zstd -q -T0 -3 | split -b "${SPLIT_PIECE:-5G}" -d -a 1 - "$ROOT/pack/part${SPLIT_PART:-0}.state."
	ls -l "$ROOT/pack"
	local n
	n=$(find "$ROOT/pack" -type f | wc -l)
	echo "pieces=$n" >> "${GITHUB_OUTPUT:-/dev/stdout}"
	[ "$n" -le $PIECES ] || { echo "::error::$n pieces, the workflow uploads $PIECES"; return 1; }
}

case ${1:-} in
	packages | disk | restore | sources | build | save) "$1" ;;
	*) sed -n '2,8p' "$0" >&2; exit 2 ;;
esac
