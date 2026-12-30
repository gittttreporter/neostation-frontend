// Added by NeoStation: going back in time through earlier save states.
#ifndef LIBRETRODROID_REWIND_H
#define LIBRETRODROID_REWIND_H

#include <atomic>
#include <cstddef>
#include <cstdint>
#include <deque>
#include <functional>
#include <vector>

namespace libretrodroid {

/**
 * Keeps a state every few frames, as compressed differences from the next one.
 * [setEnabled] and [setActive] are safe from any thread; the rest belongs to
 * the thread running the core.
 */
class Rewind {
public:
    /** The core's state functions. */
    struct Core {
        std::function<size_t()> size;
        std::function<bool(void*, size_t)> save;
        std::function<bool(const void*, size_t)> load;
    };

    static Rewind& getInstance() {
        static Rewind instance;
        return instance;
    }

    void setEnabled(bool value) { enabled = value; }
    void setActive(bool value) { active = value; }
    bool isActive() const { return enabled && active; }

    /** Call after each frame run forwards. */
    void capture(const Core& core);
    /** Call for each frame shown while active; true when an earlier state was loaded. */
    bool stepBack(const Core& core);
    void clear();

    static constexpr int FRAMES_PER_STATE = 6;
    static constexpr int FRAMES_PER_STEP = 3;

private:
    static constexpr size_t MAX_STATE = 8u << 20;
    static constexpr size_t MAX_HISTORY = 64u << 20;

    std::atomic<bool> enabled{false};
    std::atomic<bool> active{false};
    std::vector<uint8_t> last;
    std::vector<uint8_t> current;
    std::deque<std::vector<uint8_t>> history;
    size_t historySize = 0;
    int framesRun = 0;
    int framesShown = 0;
};

} // namespace libretrodroid

#endif
