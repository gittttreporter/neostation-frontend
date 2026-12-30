// Added by NeoStation: see discreader.h.
#include "discreader.h"

#include <sys/stat.h>
#include <unistd.h>
#include <zlib.h>

#include <algorithm>
#include <cstdio>
#include <cstring>
#include <vector>

namespace libretrodroid {

namespace {

// rcheevos opens by path only; one game is identified at a time.
int discFd = -1;

struct Disc {
    int fd = -1;
    int64_t position = 0;
    int64_t size = 0;
    // CSO only; blockSize 0 means the file is read as it is.
    uint32_t blockSize = 0;
    uint8_t shift = 0;
    std::vector<uint32_t> index;
    std::vector<uint8_t> block;
    int64_t cached = -1;
};

bool readAt(int fd, void* buffer, size_t length, int64_t offset) {
    auto* target = static_cast<uint8_t*>(buffer);
    while (length > 0) {
        ssize_t count = pread(fd, target, length, offset);
        if (count <= 0) return false;
        target += count;
        offset += count;
        length -= static_cast<size_t>(count);
    }
    return true;
}

uint32_t le32(const uint8_t* bytes) {
    return bytes[0] | bytes[1] << 8 | bytes[2] << 16 | static_cast<uint32_t>(bytes[3]) << 24;
}

// Version 1 CSO: a header, one offset per block, raw deflate blocks.
bool openCso(Disc& disc) {
    uint8_t header[24];
    if (!readAt(disc.fd, header, sizeof(header), 0) || memcmp(header, "CISO", 4) != 0) return false;
    uint64_t total = le32(header + 8) | static_cast<uint64_t>(le32(header + 12)) << 32;
    uint32_t blockSize = le32(header + 16);
    // A UMD holds under 2 GB; anything far beyond it is a broken header.
    if (header[20] > 1 || blockSize < 2048 || blockSize > (1u << 20) || total == 0 ||
        total > (8ull << 30)) {
        return false;
    }
    disc.index.resize(static_cast<size_t>((total + blockSize - 1) / blockSize) + 1);
    std::vector<uint8_t> raw(disc.index.size() * 4);
    if (!readAt(disc.fd, raw.data(), raw.size(), sizeof(header))) return false;
    for (size_t i = 0; i < disc.index.size(); i++) disc.index[i] = le32(&raw[i * 4]);
    disc.blockSize = blockSize;
    disc.shift = header[21];
    disc.size = static_cast<int64_t>(total);
    disc.block.resize(blockSize);
    return true;
}

bool loadBlock(Disc& disc, int64_t number) {
    if (disc.cached == number) return true;
    disc.cached = -1;
    uint32_t entry = disc.index[number];
    int64_t start = static_cast<int64_t>(entry & 0x7fffffffu) << disc.shift;
    int64_t end = static_cast<int64_t>(disc.index[number + 1] & 0x7fffffffu) << disc.shift;
    size_t wanted = static_cast<size_t>(
        std::min<int64_t>(disc.blockSize, disc.size - number * disc.blockSize));
    if (entry & 0x80000000u) {
        if (!readAt(disc.fd, disc.block.data(), wanted, start)) return false;
    } else {
        // Alignment can pad a block, but never to twice its size.
        if (end <= start || end - start > 2 * static_cast<int64_t>(disc.blockSize)) return false;
        std::vector<uint8_t> packed(static_cast<size_t>(end - start));
        if (!readAt(disc.fd, packed.data(), packed.size(), start)) return false;
        z_stream stream{};
        if (inflateInit2(&stream, -15) != Z_OK) return false;
        stream.next_in = packed.data();
        stream.avail_in = static_cast<uInt>(packed.size());
        stream.next_out = disc.block.data();
        stream.avail_out = static_cast<uInt>(wanted);
        inflate(&stream, Z_FINISH);
        size_t produced = stream.total_out;
        inflateEnd(&stream);
        if (produced != wanted) return false;
    }
    disc.cached = number;
    return true;
}

void* openDisc(const char*) {
    struct stat info{};
    if (discFd < 0 || fstat(discFd, &info) != 0) return nullptr;
    auto* disc = new Disc();
    disc->fd = discFd;
    char magic[4];
    if (readAt(discFd, magic, 4, 0) && memcmp(magic, "CISO", 4) == 0) {
        if (!openCso(*disc)) {
            delete disc;
            return nullptr;
        }
    } else {
        disc->size = info.st_size;
    }
    return disc;
}

void seekDisc(void* handle, int64_t offset, int origin) {
    auto* disc = static_cast<Disc*>(handle);
    int64_t base = origin == SEEK_SET ? 0 : origin == SEEK_CUR ? disc->position : disc->size;
    disc->position = base + offset;
}

int64_t tellDisc(void* handle) {
    return static_cast<Disc*>(handle)->position;
}

size_t readDisc(void* handle, void* buffer, size_t requested) {
    auto& disc = *static_cast<Disc*>(handle);
    if (disc.position < 0 || disc.position >= disc.size) return 0;
    size_t length = static_cast<size_t>(
        std::min<int64_t>(static_cast<int64_t>(requested), disc.size - disc.position));
    auto* target = static_cast<uint8_t*>(buffer);
    size_t done = 0;
    while (done < length) {
        size_t step = length - done;
        if (disc.blockSize == 0) {
            if (!readAt(disc.fd, target + done, step, disc.position)) break;
        } else {
            int64_t number = disc.position / disc.blockSize;
            size_t within = static_cast<size_t>(disc.position % disc.blockSize);
            step = std::min(step, disc.blockSize - within);
            if (!loadBlock(disc, number)) break;
            memcpy(target + done, disc.block.data() + within, step);
        }
        disc.position += static_cast<int64_t>(step);
        done += step;
    }
    return done;
}

void closeDisc(void* handle) {
    delete static_cast<Disc*>(handle);
}

} // namespace

rc_hash_callbacks_t discReaderCallbacks(int fd) {
    discFd = fd;
    rc_hash_callbacks_t callbacks{};
    callbacks.filereader = {openDisc, seekDisc, tellDisc, readDisc, closeDisc};
    rc_hash_get_default_cdreader(&callbacks.cdreader);
    return callbacks;
}

} // namespace libretrodroid
