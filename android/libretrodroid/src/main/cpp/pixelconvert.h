// Added by NeoStation.
#ifndef LIBRETRODROID_PIXELCONVERT_H
#define LIBRETRODROID_PIXELCONVERT_H

#include <cstddef>
#include <cstdint>
#include <vector>

namespace libretrodroid {

/** Packs an XRGB8888 frame, whose rows are [pitch] bytes apart, into RGB565 without gaps. */
inline void xrgb8888ToRgb565(
    const void* data, unsigned width, unsigned height, size_t pitch, std::vector<uint16_t>& out
) {
    out.resize(static_cast<size_t>(width) * height);
    auto* rows = static_cast<const uint8_t*>(data);
    size_t i = 0;
    for (unsigned y = 0; y < height; y++) {
        auto* row = reinterpret_cast<const uint32_t*>(rows + y * pitch);
        for (unsigned x = 0; x < width; x++) {
            uint32_t pixel = row[x];
            out[i++] = static_cast<uint16_t>(
                ((pixel >> 8) & 0xF800) | ((pixel >> 5) & 0x07E0) | ((pixel >> 3) & 0x001F));
        }
    }
}

} // namespace libretrodroid

#endif
