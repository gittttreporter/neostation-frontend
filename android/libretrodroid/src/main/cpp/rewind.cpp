// Added by NeoStation: see rewind.h.
#include "rewind.h"

#include <jni.h>
#include <zlib.h>

namespace libretrodroid {

void Rewind::capture(const Core& core) {
    if (!enabled || ++framesRun < FRAMES_PER_STATE) return;
    framesRun = 0;
    size_t size = core.size();
    // States this large would cost too much to copy several times a second.
    if (size == 0 || size > MAX_STATE) return;
    current.assign(size, 0);
    if (!core.save(current.data(), size)) return;
    if (last.size() != size) {
        clear();
        last.swap(current);
        return;
    }
    // Most bytes don't change, so the difference compresses very well.
    for (size_t i = 0; i < size; i++) last[i] ^= current[i];
    uLongf packedSize = compressBound(size);
    std::vector<uint8_t> packed(packedSize);
    if (compress2(packed.data(), &packedSize, last.data(), size, Z_BEST_SPEED) == Z_OK) {
        packed.resize(packedSize);
        packed.shrink_to_fit();
        historySize += packed.size();
        history.push_back(std::move(packed));
        while (historySize > MAX_HISTORY && !history.empty()) {
            historySize -= history.front().size();
            history.pop_front();
        }
    } else {
        history.clear();
        historySize = 0;
    }
    last.swap(current);
}

bool Rewind::stepBack(const Core& core) {
    if (++framesShown < FRAMES_PER_STEP) return false;
    framesShown = 0;
    framesRun = 0;
    if (history.empty()) return false;
    std::vector<uint8_t> difference(last.size());
    uLongf size = difference.size();
    bool read = uncompress(difference.data(), &size, history.back().data(),
                           history.back().size()) == Z_OK && size == last.size();
    historySize -= history.back().size();
    history.pop_back();
    if (!read) {
        clear();
        return false;
    }
    for (size_t i = 0; i < last.size(); i++) last[i] ^= difference[i];
    return core.load(last.data(), last.size());
}

void Rewind::clear() {
    last.clear();
    history.clear();
    historySize = 0;
    framesRun = 0;
}

} // namespace libretrodroid

extern "C" JNIEXPORT void JNICALL
Java_com_swordfish_libretrodroid_Rewind_setEnabled(JNIEnv*, jobject, jboolean enabled) {
    libretrodroid::Rewind::getInstance().setEnabled(enabled);
}

extern "C" JNIEXPORT void JNICALL
Java_com_swordfish_libretrodroid_Rewind_setActive(JNIEnv*, jobject, jboolean active) {
    libretrodroid::Rewind::getInstance().setActive(active);
}
