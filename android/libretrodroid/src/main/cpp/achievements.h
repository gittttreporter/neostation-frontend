// Added by NeoStation: RetroAchievements for the running game, through rcheevos.
#ifndef LIBRETRODROID_ACHIEVEMENTS_H
#define LIBRETRODROID_ACHIEVEMENTS_H

#include <jni.h>

#include <map>
#include <mutex>
#include <string>

#include "rc_client.h"
#include "rc_libretro.h"

namespace libretrodroid {

/**
 * One rc_client, softcore only. Requests to the server are handed to the Java
 * listener, which answers with [respond]. All calls are serialized.
 */
class Achievements {
public:
    static Achievements& getInstance() {
        static Achievements instance;
        return instance;
    }

    void create(JNIEnv* env, jobject newListener);
    void destroy(JNIEnv* env);
    void loginWithPassword(const std::string& username, const std::string& password);
    void loginWithToken(const std::string& username, const std::string& token);
    void logout();
    /**
     * Identifies the game once the core's memory is there. With [fd] >= 0 the
     * game is read from it and [path] only names its type.
     */
    void loadGame(uint32_t console, const std::string& path, int fd);
    void respond(long id, const std::string& body, int status);
    /** Checks the achievements against the frame just run. */
    void frame();
    /** Forgets progress towards achievements, after a save state is loaded. */
    void reset();
    std::string userAgentClause();

private:
    static uint32_t readMemory(uint32_t address, uint8_t* buffer, uint32_t length, rc_client_t* client);
    static void serverCall(const rc_api_request_t* request, rc_client_server_callback_t callback,
                           void* callbackData, rc_client_t* client);
    static void onEvent(const rc_client_event_t* event, rc_client_t* client);
    static void onLogin(int result, const char* error, rc_client_t* client, void* userdata);
    static void onGameLoaded(int result, const char* error, rc_client_t* client, void* userdata);

    /** Calls the listener's [name]; [fill] makes its arguments. */
    /** Starts the pending load if memory is there, or [force] is set. */
    void tryLoad(bool force);

    template <typename Fill>
    void notify(const char* name, const char* signature, Fill fill);

    std::recursive_mutex mutex;
    JavaVM* vm = nullptr;
    jobject listener = nullptr;
    rc_client_t* client = nullptr;
    rc_libretro_memory_regions_t regions{};
    uint32_t consoleId = 0;
    std::string gamePath;
    bool loadPending = false;
    int framesWaited = 0;
    std::map<long, std::pair<rc_client_server_callback_t, void*>> pending;
    long nextRequest = 0;
};

} // namespace libretrodroid

#endif
