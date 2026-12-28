"""将同目录的交付 ZIP 解压到“乙方交付”，也可指定压缩包和输出目录。"""

import argparse
import ntpath
from pathlib import Path, PureWindowsPath
import shutil
import stat
import sys
from tempfile import TemporaryDirectory
from zipfile import BadZipFile, ZipFile, ZipInfo


DIRECTORY = Path(__file__).resolve().parent
DEFAULT_ARCHIVE = DIRECTORY / "乙方负责部分_完整交付.zip"
DEFAULT_OUTPUT = DIRECTORY / "乙方交付"
is_reserved = getattr(ntpath, "isreserved", lambda name: PureWindowsPath(name).is_reserved())


def member_path(info: ZipInfo) -> Path:
    parts = info.orig_filename.replace("\\", "/").removesuffix("/").split("/")
    if any(
        not part
        or part in {".", ".."}
        or part.endswith((" ", "."))
        or is_reserved(part)
        or any(char in '<>:"|?*' or ord(char) < 32 for char in part)
        for part in parts
    ):
        raise ValueError(f"ZIP 中有不安全的路径：{info.orig_filename!r}")
    kind = stat.S_IFMT(info.external_attr >> 16)
    if kind not in {0, stat.S_IFREG, stat.S_IFDIR}:
        raise ValueError(f"ZIP 中有不支持的特殊文件：{info.orig_filename!r}")
    return Path(*parts)


def unpack(archive: Path, destination: Path) -> tuple[int, int]:
    with archive.open("rb") as stream:
        if stream.readline(80).rstrip() == b"version https://git-lfs.github.com/spec/v1":
            raise ValueError(f"{archive.name} 是 Git LFS 指针，请先从仓库获取实际压缩包")

    if destination.exists() or destination.is_symlink():
        raise FileExistsError(f"输出路径已存在：{destination}。可用 --output 指定新目录")
    destination.parent.mkdir(parents=True, exist_ok=True)

    with ZipFile(archive) as source:
        members = [(info, member_path(info)) for info in source.infolist()]
        size = sum(info.file_size for info, _ in members)
        if size > shutil.disk_usage(destination.parent).free:
            raise OSError(f"可用磁盘空间不足，解压至少需要 {size:,} 字节")

        # 校验和读取全部成功后，才发布最终输出目录。
        with TemporaryDirectory(prefix=".unpack-", dir=destination.parent) as temporary:
            staging = Path(temporary) / "files"
            staging.mkdir()
            files = 0
            for info, relative in members:
                target = staging / relative
                if info.is_dir():
                    target.mkdir(parents=True, exist_ok=True)
                    continue
                target.parent.mkdir(parents=True, exist_ok=True)
                with source.open(info) as data, target.open("xb") as output:
                    shutil.copyfileobj(data, output, length=1024 * 1024)
                files += 1
            staging.rename(destination)
    return files, size


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("archive", type=Path, nargs="?", default=DEFAULT_ARCHIVE, help="ZIP 文件路径")
    parser.add_argument("-o", "--output", type=Path, default=DEFAULT_OUTPUT, help="新建的解压目录")
    args = parser.parse_args()
    destination = args.output.absolute()
    try:
        files, size = unpack(args.archive, destination)
    except (OSError, ValueError, BadZipFile, RuntimeError) as exc:
        print(f"解压失败：{exc}", file=sys.stderr)
        return 1
    print(f"解压完成：{destination}")
    print(f"共 {files:,} 个文件，{size:,} 字节")
    return 0


if __name__ == "__main__":
    sys.exit(main())
