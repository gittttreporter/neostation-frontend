// Added by NeoStation: RetroAchievements for the running game, through rcheevos.
#include "achievements.h"

#include <cstring>
#include <vector>

#include "discreader.h"
#include "environment.h"
#include "libretrodroid.h"

namespace libretrodroid {

// Strings cross JNI as UTF-8 bytes: NewStringUTF rejects some valid UTF-8.
jbyteArray bytes(JNIEnv* env, const char* text) {
    if (text == nullptr) return nullptr;
    auto length = static_cast<jsize>(strlen(text));
    jbyteArray array = env->NewByteArray(length);
    env->SetByteArrayRegion(array, 0, length, reinterpret_cast<const jbyte*>(text));
    return array;
}

std::string text(JNIEnv* env, jbyteArray array) {
    if (array == nullptr) return "";
    std::string result(static_cast<size_t>(env->GetArrayLength(array)), '\0');
    env->GetByteArrayRegion(array, 0, static_cast<jsize>(result.size()),
                            reinterpret_cast<jbyte*>(&result[0]));
    return result;
}

void coreMemory(uint32_t id, rc_libretro_core_memory_info_t* info) {
    LibretroDroid::getInstance().getMemory(id, &info->data, &info->size);
}

template <typename Fill>
void Achievements::notify(const char* name, const char* signature, Fill fill) {
    JNIEnv* env = nullptr;
    if (listener == nullptr || vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK) {
        return;
    }
    env->PushLocalFrame(16);
    jclass type = env->GetObjectClass(listener);
    jmethodID method = env->GetMethodID(type, name, signature);
    if (method != nullptr) {
        std::vector<jvalue> arguments = fill(env);
        env->CallVoidMethodA(listener, method, arguments.data());
    }
    if (env->ExceptionCheck()) env->ExceptionClear();
    env->PopLocalFrame(nullptr);
}

void Achievements::create(JNIEnv* env, jobject newListener) {
    destroy(env);
    std::lock_guard<std::recursive_mutex> lock(mutex);
    env->GetJavaVM(&vm);
    listener = env->NewGlobalRef(newListener);
    client = rc_client_create(readMemory, serverCall);
    rc_client_set_hardcore_enabled(client, 0);
    rc_client_set_event_handler(client, onEvent);
}

void Achievements::destroy(JNIEnv* env) {
    std::lock_guard<std::recursive_mutex> lock(mutex);
    // Late responses find nothing to call.
    pending.clear();
    if (client != nullptr) rc_client_destroy(client);
    client = nullptr;
    rc_libretro_memory_destroy(&regions);
    consoleId = 0;
    loadPending = false;
    if (listener != nullptr) env->DeleteGlobalRef(listener);
    listener = nullptr;
}

void Achievements::loginWithPassword(const std::string& username, const std::string& password) {
    std::lock_guard<std::recursive_mutex> lock(mutex);
    if (client == nullptr) return;
    rc_client_begin_login_with_password(client, username.c_str(), password.c_str(), onLogin, nullptr);
}

void Achievements::loginWithToken(const std::string& username, const std::string& token) {
    std::lock_guard<std::recursive_mutex> lock(mutex);
    if (client == nullptr) return;
    rc_client_begin_login_with_token(client, username.c_str(), token.c_str(), onLogin, nullptr);
}

void Achievements::logout() {
    std::lock_guard<std::recursive_mutex> lock(mutex);
    if (client != nullptr) rc_client_logout(client);
}

void Achievements::loadGame(uint32_t console, const std::string& path, int fd) {
    std::lock_guard<std::recursive_mutex> lock(mutex);
    if (client == nullptr) return;
    consoleId = console;
    gamePath = path;
    if (fd >= 0) {
        rc_hash_callbacks_t callbacks = discReaderCallbacks(fd);
        rc_client_set_hash_callbacks(client, &callbacks);
    }
    loadPending = true;
    framesWaited = 0;
    tryLoad(false);
}

void Achievements::tryLoad(bool force) {
    const auto& descriptors = Environment::getInstance().getMemoryDescriptors();
    rc_libretro_core_memory_info_t ram{};
    coreMemory(RETRO_MEMORY_SYSTEM_RAM, &ram);
    // Some cores (PSP) only have memory once the game has booted.
    if (!force && ram.data == nullptr && descriptors.empty()) return;
    loadPending = false;

    struct retro_memory_map map{};
    map.descriptors = descriptors.data();
    map.num_descriptors = static_cast<unsigned>(descriptors.size());
    rc_libretro_memory_destroy(&regions);
    rc_libretro_memory_init(&regions, descriptors.empty() ? nullptr : &map, coreMemory, consoleId);

    rc_client_begin_identify_and_load_game(client, consoleId, gamePath.c_str(), nullptr, 0,
                                           onGameLoaded, nullptr);
}

void Achievements::respond(long id, const std::string& body, int status) {
    std::lock_guard<std::recursive_mutex> lock(mutex);
    auto request = pending.find(id);
    if (request == pending.end()) return;
    auto callback = request->second;
    pending.erase(request);

    rc_api_server_response_t response{};
    response.body = body.c_str();
    response.body_length = body.size();
    response.http_status_code = status;
    callback.first(&response, callback.second);
}

void Achievements::frame() {
    std::lock_guard<std::recursive_mutex> lock(mutex);
    if (client == nullptr) return;
    if (loadPending) tryLoad(++framesWaited >= 600);
    rc_client_do_frame(client);
}

void Achievements::reset() {
    std::lock_guard<std::recursive_mutex> lock(mutex);
    if (client != nullptr) rc_client_reset(client);
}

std::string Achievements::userAgentClause() {
    std::lock_guard<std::recursive_mutex> lock(mutex);
    char buffer[64] = {0};
    if (client != nullptr) rc_client_get_user_agent_clause(client, buffer, sizeof(buffer));
    return buffer;
}

uint32_t Achievements::readMemory(uint32_t address, uint8_t* buffer, uint32_t length, rc_client_t*) {
    return rc_libretro_memory_read(&getInstance().regions, address, buffer, length);
}

void Achievements::serverCall(const rc_api_request_t* request, rc_client_server_callback_t callback,
                              void* callbackData, rc_client_t*) {
    auto& self = getInstance();
    long id = ++self.nextRequest;
    self.pending[id] = {callback, callbackData};
    self.notify("onRequest", "(J[B[B[B)V", [&](JNIEnv* env) {
        std::vector<jvalue> values(4);
        values[0].j = id;
        values[1].l = bytes(env, request->url);
        values[2].l = bytes(env, request->post_data);
        values[3].l = bytes(env, request->content_type);
        return values;
    });
}

void Achievements::onEvent(const rc_client_event_t* event, rc_client_t* client) {
    auto& self = getInstance();
    if (event->type == RC_CLIENT_EVENT_ACHIEVEMENT_TRIGGERED) {
        self.notify("onUnlocked", "([BI)V", [&](JNIEnv* env) {
            std::vector<jvalue> values(2);
            values[0].l = bytes(env, event->achievement->title);
            values[1].i = static_cast<jint>(event->achievement->points);
            return values;
        });
    } else if (event->type == RC_CLIENT_EVENT_GAME_COMPLETED) {
        const rc_client_game_t* game = rc_client_get_game_info(client);
        self.notify("onCompleted", "([B)V", [&](JNIEnv* env) {
            std::vector<jvalue> values(1);
            values[0].l = bytes(env, game ? game->title : "");
            return values;
        });
    }
}

void Achievements::onLogin(int result, const char* error, rc_client_t* client, void*) {
    const rc_client_user_t* user = result == RC_OK ? rc_client_get_user_info(client) : nullptr;
    getInstance().notify("onLogin", "(I[B[B[B)V", [&](JNIEnv* env) {
        std::vector<jvalue> values(4);
        values[0].i = result;
        values[1].l = bytes(env, user ? user->username : nullptr);
        values[2].l = bytes(env, user ? user->token : nullptr);
        values[3].l = bytes(env, error);
        return values;
    });
}

void Achievements::onGameLoaded(int result, const char* error, rc_client_t* client, void*) {
    const rc_client_game_t* game = result == RC_OK ? rc_client_get_game_info(client) : nullptr;
    rc_client_user_game_summary_t summary{};
    if (game != nullptr) rc_client_get_user_game_summary(client, &summary);
    getInstance().notify("onGameLoaded", "([BII[B)V", [&](JNIEnv* env) {
        std::vector<jvalue> values(4);
        values[0].l = bytes(env, game ? game->title : nullptr);
        values[1].i = static_cast<jint>(summary.num_unlocked_achievements);
        values[2].i = static_cast<jint>(summary.num_core_achievements);
        values[3].l = bytes(env, error);
        return values;
    });
}

} // namespace libretrodroid

using libretrodroid::Achievements;
using libretrodroid::text;

#define ACHIEVEMENTS_JNI(type, name) \
    extern "C" JNIEXPORT type JNICALL Java_com_swordfish_libretrodroid_Achievements_##name

ACHIEVEMENTS_JNI(void, create)(JNIEnv* env, jobject, jobject listener) {
    Achievements::getInstance().create(env, listener);
}

ACHIEVEMENTS_JNI(void, destroy)(JNIEnv* env, jobject) {
    Achievements::getInstance().destroy(env);
}

ACHIEVEMENTS_JNI(void, loginWithPassword)(JNIEnv* env, jobject, jbyteArray user, jbyteArray password) {
    Achievements::getInstance().loginWithPassword(text(env, user), text(env, password));
}

ACHIEVEMENTS_JNI(void, loginWithToken)(JNIEnv* env, jobject, jbyteArray user, jbyteArray token) {
    Achievements::getInstance().loginWithToken(text(env, user), text(env, token));
}

ACHIEVEMENTS_JNI(void, logout)(JNIEnv*, jobject) {
    Achievements::getInstance().logout();
}

ACHIEVEMENTS_JNI(void, loadGame)(JNIEnv* env, jobject, jint console, jbyteArray path, jint fd) {
    Achievements::getInstance().loadGame(static_cast<uint32_t>(console), text(env, path), fd);
}

ACHIEVEMENTS_JNI(void, respond)(JNIEnv* env, jobject, jlong id, jbyteArray body, jint status) {
    Achievements::getInstance().respond(static_cast<long>(id), text(env, body), status);
}

ACHIEVEMENTS_JNI(void, reset)(JNIEnv*, jobject) {
    Achievements::getInstance().reset();
}

ACHIEVEMENTS_JNI(jbyteArray, userAgentClause)(JNIEnv* env, jobject) {
    return libretrodroid::bytes(env, Achievements::getInstance().userAgentClause().c_str());
}
