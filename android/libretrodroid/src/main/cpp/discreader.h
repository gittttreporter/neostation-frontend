// Added by NeoStation: lets rcheevos hash a disc image the app holds only as a
// file descriptor, unpacking CSO and CHD (compressed images) on the way.
#ifndef LIBRETRODROID_DISCREADER_H
#define LIBRETRODROID_DISCREADER_H

#include "rc_hash.h"

namespace libretrodroid {

/**
 * A reader over [fd] for every file rcheevos opens. The descriptor stays the
 * caller's: it is read with pread and never closed or moved.
 */
rc_hash_callbacks_t discReaderCallbacks(int fd);

} // namespace libretrodroid

#endif
