#include <jni.h>
#include <opus.h>
#include <memory>

namespace {
struct Codec {
    OpusEncoder* encoder = nullptr;
    OpusDecoder* decoder = nullptr;
    ~Codec() {
        if (encoder) opus_encoder_destroy(encoder);
        if (decoder) opus_decoder_destroy(decoder);
    }
};
}
#define BT(name) Java_com_yexinghe_pocketktv_Native_##name

extern "C" JNIEXPORT jlong JNICALL BT(createCodec)(JNIEnv*, jobject, jboolean send) {
    auto codec = std::make_unique<Codec>();
    int status = OPUS_OK;
    if (send) {
        codec->encoder = opus_encoder_create(48000,1,OPUS_APPLICATION_RESTRICTED_LOWDELAY,&status);
        if (status==OPUS_OK) status = opus_encoder_ctl(codec->encoder, OPUS_SET_BITRATE(64000));
        if (status==OPUS_OK) status = opus_encoder_ctl(codec->encoder, OPUS_SET_COMPLEXITY(5));
    } else codec->decoder = opus_decoder_create(48000,1,&status);
    return status==OPUS_OK ? reinterpret_cast<jlong>(codec.release()) : 0;
}
extern "C" JNIEXPORT void JNICALL BT(destroyCodec)(JNIEnv*, jobject, jlong handle) {
    delete reinterpret_cast<Codec*>(handle);
}
extern "C" JNIEXPORT jbyteArray JNICALL BT(convert)(JNIEnv* env, jobject, jlong handle, jbyteArray input) {
    auto& codec = *reinterpret_cast<Codec*>(handle);
    const int bytes = env->GetArrayLength(input);
    int16_t pcm[480];
    unsigned char encoded[400];
    int length;
    jbyte* output;
    if (codec.encoder) {
        if (bytes!=960) return nullptr;
        env->GetByteArrayRegion(input,0,bytes,reinterpret_cast<jbyte*>(pcm));
        length = opus_encode(codec.encoder,pcm,480,encoded,sizeof(encoded));
        if (length<1) return nullptr;
        output = reinterpret_cast<jbyte*>(encoded);
    } else {
        if (bytes<1 || bytes>400) return nullptr;
        env->GetByteArrayRegion(input,0,bytes,reinterpret_cast<jbyte*>(encoded));
        if (opus_decode(codec.decoder,encoded,bytes,pcm,480,0)!=480) return nullptr;
        length = sizeof(pcm);
        output = reinterpret_cast<jbyte*>(pcm);
    }
    auto array = env->NewByteArray(length);
    env->SetByteArrayRegion(array,0,length,output);
    return array;
}
