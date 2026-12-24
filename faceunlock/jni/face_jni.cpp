// SPDX-License-Identifier: Apache-2.0
#include <jni.h>

#include <memory>

#include "face.h"

using x605f::Bytes;
using x605f::Face;
using x605f::FaceEngine;

namespace {

// The engine and the last face found
struct Session {
    std::unique_ptr<FaceEngine> engine;
    Face face;
    bool found = false;
};

Session* of(jlong handle) { return reinterpret_cast<Session*>(handle); }

// Read access to a Java array
struct Array {
    Array(JNIEnv* env, jbyteArray array)
            : env(env), array(array), data(env->GetByteArrayElements(array, nullptr)), size(env->GetArrayLength(array)) {}
    ~Array() {
        if (data) env->ReleaseByteArrayElements(array, data, JNI_ABORT);
    }
    Bytes bytes() const { return {reinterpret_cast<const uint8_t*>(data), data ? size_t(size) : 0}; }

    JNIEnv* env;
    jbyteArray array;
    jbyte* data;
    jsize size;
};

}  // namespace

extern "C" JNIEXPORT jlong JNICALL Java_org_lineageos_x605f_faceunlock_FaceEngine_create(JNIEnv* env, jclass,
        jbyteArray detect, jbyteArray recognize, jbyteArray live27, jbyteArray live40, jint threads) {
    const Array a(env, detect), b(env, recognize), c(env, live27), d(env, live40);
    std::unique_ptr<Session> session(new Session);
    session->engine = FaceEngine::create(a.bytes(), b.bytes(), c.bytes(), d.bytes(), threads);
    return session->engine ? reinterpret_cast<jlong>(session.release()) : 0;
}

extern "C" JNIEXPORT void JNICALL Java_org_lineageos_x605f_faceunlock_FaceEngine_destroy(JNIEnv*, jclass,
        jlong handle) {
    delete of(handle);
}

// Width and height of the upright picture, then place, size, light and score of the face. Null without a face.
extern "C" JNIEXPORT jfloatArray JNICALL Java_org_lineageos_x605f_faceunlock_FaceEngine_find(JNIEnv* env, jclass,
        jlong handle, jbyteArray nv21, jint width, jint height, jint rotation) {
    Session* session = of(handle);
    session->found = false;
    {
        const Array picture(env, nv21);
        const Bytes bytes = picture.bytes();
        if (!bytes.data || !session->engine->setPicture(bytes.data, bytes.size, width, height, rotation)) return nullptr;
    }
    if (!session->engine->detect(&session->face)) return nullptr;
    session->found = true;
    const Face& face = session->face;
    const jfloat values[8] = {jfloat(session->engine->width()), jfloat(session->engine->height()), face.x, face.y,
            face.width, face.height, session->engine->light(face), face.score};
    jfloatArray result = env->NewFloatArray(8);
    if (result) env->SetFloatArrayRegion(result, 0, 8, values);
    return result;
}

extern "C" JNIEXPORT jfloatArray JNICALL Java_org_lineageos_x605f_faceunlock_FaceEngine_measure(JNIEnv* env, jclass,
        jlong handle) {
    Session* session = of(handle);
    jfloat values[FaceEngine::FEATURES];
    if (!session->found || !session->engine->measure(session->face, values)) return nullptr;
    jfloatArray result = env->NewFloatArray(FaceEngine::FEATURES);
    if (result) env->SetFloatArrayRegion(result, 0, FaceEngine::FEATURES, values);
    return result;
}

extern "C" JNIEXPORT jfloat JNICALL Java_org_lineageos_x605f_faceunlock_FaceEngine_live(JNIEnv*, jclass,
        jlong handle) {
    Session* session = of(handle);
    return session->found ? session->engine->live(session->face) : -1;
}
