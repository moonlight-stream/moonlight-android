#include <Limelight.h>

#include <jni.h>
#include <android/log.h>

#include <arpa/inet.h>
#include <limits.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>

#include "minisdl.h"
#include "controller_type.h"
#include "controller_list.h"
#include <sps_patcher.h>

JNIEXPORT void JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_sendMouseMove(JNIEnv *env, jclass clazz, jshort deltaX, jshort deltaY) {
    LiSendMouseMoveEvent(deltaX, deltaY);
}

JNIEXPORT void JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_sendMousePosition(JNIEnv *env, jclass clazz,
        jshort x, jshort y, jshort referenceWidth, jshort referenceHeight) {
    LiSendMousePositionEvent(x, y, referenceWidth, referenceHeight);
}

JNIEXPORT void JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_sendMouseMoveAsMousePosition(JNIEnv *env, jclass clazz,
        jshort deltaX, jshort deltaY, jshort referenceWidth, jshort referenceHeight) {
    LiSendMouseMoveAsMousePositionEvent(deltaX, deltaY, referenceWidth, referenceHeight);
}

JNIEXPORT void JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_sendMouseButton(JNIEnv *env, jclass clazz, jbyte buttonEvent, jbyte mouseButton) {
    LiSendMouseButtonEvent(buttonEvent, mouseButton);
}

JNIEXPORT void JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_sendMultiControllerInput(JNIEnv *env, jclass clazz, jshort controllerNumber,
                                                           jshort activeGamepadMask, jint buttonFlags,
                                                           jbyte leftTrigger, jbyte rightTrigger,
                                                           jshort leftStickX, jshort leftStickY,
                                                           jshort rightStickX, jshort rightStickY) {
    LiSendMultiControllerEvent(controllerNumber, activeGamepadMask, buttonFlags,
        leftTrigger, rightTrigger, leftStickX, leftStickY, rightStickX, rightStickY);
}

JNIEXPORT jint JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_sendTouchEvent(JNIEnv *env, jclass clazz,
                                                          jbyte eventType, jint pointerId,
                                                          jfloat x, jfloat y, jfloat pressureOrDistance,
                                                          jfloat contactAreaMajor, jfloat contactAreaMinor,
                                                          jshort rotation) {
    return LiSendTouchEvent(eventType, pointerId, x, y, pressureOrDistance,
                            contactAreaMajor, contactAreaMinor, rotation);
}

JNIEXPORT jint JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_sendPenEvent(JNIEnv *env, jclass clazz, jbyte eventType,
                                                        jbyte toolType, jbyte penButtons,
                                                        jfloat x, jfloat y, jfloat pressureOrDistance,
                                                        jfloat contactAreaMajor, jfloat contactAreaMinor,
                                                        jshort rotation, jbyte tilt) {
    return LiSendPenEvent(eventType, toolType, penButtons, x, y, pressureOrDistance,
                          contactAreaMajor, contactAreaMinor, rotation, tilt);
}

JNIEXPORT jint JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_sendControllerArrivalEvent(JNIEnv *env, jclass clazz,
                                                                      jbyte controllerNumber,
                                                                      jshort activeGamepadMask,
                                                                      jbyte type,
                                                                      jint supportedButtonFlags,
                                                                      jshort capabilities) {
    return LiSendControllerArrivalEvent(controllerNumber, activeGamepadMask, type, supportedButtonFlags, capabilities);
}

JNIEXPORT jint JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_sendControllerTouchEvent(JNIEnv *env, jclass clazz,
                                                                    jbyte controllerNumber,
                                                                    jbyte eventType,
                                                                    jint pointerId, jfloat x,
                                                                    jfloat y, jfloat pressure) {
    return LiSendControllerTouchEvent(controllerNumber, eventType, pointerId, x, y, pressure);
}

JNIEXPORT jint JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_sendControllerMotionEvent(JNIEnv *env, jclass clazz,
                                                                     jbyte controllerNumber,
                                                                     jbyte motionType, jfloat x,
                                                                     jfloat y, jfloat z) {
    return LiSendControllerMotionEvent(controllerNumber, motionType, x, y, z);
}

JNIEXPORT jint JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_sendControllerBatteryEvent(JNIEnv *env, jclass clazz,
                                                                      jbyte controllerNumber,
                                                                      jbyte batteryState,
                                                                      jbyte batteryPercentage) {
    return LiSendControllerBatteryEvent(controllerNumber, batteryState, batteryPercentage);
}

JNIEXPORT void JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_sendKeyboardInput(JNIEnv *env, jclass clazz, jshort keyCode, jbyte keyAction, jbyte modifiers, jbyte flags) {
    LiSendKeyboardEvent2(keyCode, keyAction, modifiers, flags);
}

JNIEXPORT void JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_sendMouseHighResScroll(JNIEnv *env, jclass clazz, jshort scrollAmount) {
    LiSendHighResScrollEvent(scrollAmount);
}

JNIEXPORT void JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_sendMouseHighResHScroll(JNIEnv *env, jclass clazz, jshort scrollAmount) {
    LiSendHighResHScrollEvent(scrollAmount);
}

JNIEXPORT void JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_sendUtf8Text(JNIEnv *env, jclass clazz, jstring text) {
    const char* utf8Text = (*env)->GetStringUTFChars(env, text, NULL);
    LiSendUtf8TextEvent(utf8Text, strlen(utf8Text));
    (*env)->ReleaseStringUTFChars(env, text, utf8Text);
}

JNIEXPORT void JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_stopConnection(JNIEnv *env, jclass clazz) {
    LiStopConnection();
}

JNIEXPORT void JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_interruptConnection(JNIEnv *env, jclass clazz) {
    LiInterruptConnection();
}

JNIEXPORT jstring JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_getStageName(JNIEnv *env, jclass clazz, jint stage) {
    return (*env)->NewStringUTF(env, LiGetStageName(stage));
}

JNIEXPORT jstring JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_findExternalAddressIP4(JNIEnv *env, jclass clazz, jstring stunHostName, jint stunPort) {
    int err;
    struct in_addr wanAddr;
    const char* stunHostNameStr = (*env)->GetStringUTFChars(env, stunHostName, NULL);

    err = LiFindExternalAddressIP4(stunHostNameStr, stunPort, &wanAddr.s_addr);
    (*env)->ReleaseStringUTFChars(env, stunHostName, stunHostNameStr);

    if (err == 0) {
        char addrStr[INET_ADDRSTRLEN];

        inet_ntop(AF_INET, &wanAddr, addrStr, sizeof(addrStr));

        __android_log_print(ANDROID_LOG_INFO, "moonlight-common-c", "Resolved WAN address to %s", addrStr);

        return (*env)->NewStringUTF(env, addrStr);
    }
    else {
        __android_log_print(ANDROID_LOG_ERROR, "moonlight-common-c", "STUN failed to get WAN address: %d", err);
        return NULL;
    }
}

JNIEXPORT jint JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_getPendingAudioDuration(JNIEnv *env, jclass clazz) {
    return LiGetPendingAudioDuration();
}

JNIEXPORT jint JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_getPendingVideoFrames(JNIEnv *env, jclass clazz) {
    return LiGetPendingVideoFrames();
}

JNIEXPORT jint JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_testClientConnectivity(JNIEnv *env, jclass clazz, jstring testServerHostName, jint referencePort, jint testFlags) {
    int ret;
    const char* testServerHostNameStr = (*env)->GetStringUTFChars(env, testServerHostName, NULL);

    ret = LiTestClientConnectivity(testServerHostNameStr, (unsigned short)referencePort, testFlags);

    (*env)->ReleaseStringUTFChars(env, testServerHostName, testServerHostNameStr);

    return ret;
}

JNIEXPORT jint JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_getPortFlagsFromStage(JNIEnv *env, jclass clazz, jint stage) {
    return LiGetPortFlagsFromStage(stage);
}

JNIEXPORT jint JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_getPortFlagsFromTerminationErrorCode(JNIEnv *env, jclass clazz, jint errorCode) {
    return LiGetPortFlagsFromTerminationErrorCode(errorCode);
}

JNIEXPORT jstring JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_stringifyPortFlags(JNIEnv *env, jclass clazz, jint portFlags, jstring separator) {
    const char* separatorStr = (*env)->GetStringUTFChars(env, separator, NULL);
    char outputBuffer[512];

    LiStringifyPortFlags(portFlags, separatorStr, outputBuffer, sizeof(outputBuffer));

    (*env)->ReleaseStringUTFChars(env, separator, separatorStr);
    return (*env)->NewStringUTF(env, outputBuffer);
}

JNIEXPORT jlong JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_getEstimatedRttInfo(JNIEnv *env, jclass clazz) {
    uint32_t rtt, variance;

    if (!LiGetEstimatedRttInfo(&rtt, &variance)) {
        return -1;
    }

    return ((uint64_t)rtt << 32U) | variance;
}

JNIEXPORT jstring JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_getLaunchUrlQueryParameters(JNIEnv *env, jclass clazz) {
    return (*env)->NewStringUTF(env, LiGetLaunchUrlQueryParameters());
}

JNIEXPORT jbyte JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_guessControllerType(JNIEnv *env, jclass clazz, jint vendorId, jint productId) {
    unsigned int unDeviceID = MAKE_CONTROLLER_ID(vendorId, productId);
    for (int i = 0; i < sizeof(arrControllers) / sizeof(arrControllers[0]); i++) {
        if (unDeviceID == arrControllers[i].m_unDeviceID) {
            switch (arrControllers[i].m_eControllerType) {
                case k_eControllerType_XBox360Controller:
                case k_eControllerType_XBoxOneController:
                case k_eControllerType_XBoxEliteController:
                    return LI_CTYPE_XBOX;

                case k_eControllerType_PS3Controller:
                case k_eControllerType_PS4Controller:
                case k_eControllerType_PS5Controller:
                case k_eControllerType_PS5EdgeController:
                    return LI_CTYPE_PS;

                case k_eControllerType_WiiController:
                case k_eControllerType_SwitchProController:
                case k_eControllerType_SwitchJoyConLeft:
                case k_eControllerType_SwitchJoyConRight:
                case k_eControllerType_SwitchJoyConPair:
                case k_eControllerType_SwitchInputOnlyController:
                case k_eControllerType_Switch2ProController:
                case k_eControllerType_Switch2InputOnlyController:
                    return LI_CTYPE_NINTENDO;

                case k_eControllerType_SteamController:
                case k_eControllerType_SteamControllerV2:
                case k_eControllerType_SteamControllerNeptune:
                case k_eControllerType_SteamControllerTriton:
                case k_eControllerType_HoriSteamController:
                case k_eControllerType_UnknownSteamController:
                    return LI_CTYPE_STEAM;

                default:
                    return LI_CTYPE_UNKNOWN;
            }
        }
    }
    return LI_CTYPE_UNKNOWN;
}

JNIEXPORT jboolean JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_guessControllerHasPaddles(JNIEnv *env, jclass clazz, jint vendorId, jint productId) {
    // Xbox Elite and DualSense Edge controllers have paddles
    return SDL_IsJoystickXboxOneElite(vendorId, productId) || SDL_IsJoystickDualSenseEdge(vendorId, productId);
}

JNIEXPORT jboolean JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_guessControllerHasShareButton(JNIEnv *env, jclass clazz, jint vendorId, jint productId) {
    // Xbox Series X controllers have a share button
    return SDL_IsJoystickXboxSeriesX(vendorId, productId);
}

JNIEXPORT jstring JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_generatePairingPin(JNIEnv *env, jclass clazz) {
    char* pin = LiGeneratePairingPin();
    if (pin == NULL) {
        return NULL;
    }

    jstring pinStr = (*env)->NewStringUTF(env, pin);
    LiFreePairingPin(pin);
    return pinStr;
}

JNIEXPORT jobject JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_generateClientKeyPair(JNIEnv *env, jclass clazz,
                                                                 jstring algorithm, jstring parameter,
                                                                 jstring commonName, jint validityDays) {
    const char* algorithmStr = NULL;
    const char* parameterStr = NULL;
    const char* commonNameStr = NULL;
    PCLIENT_KEYPAIR keyPair = NULL;
    jobject result = NULL;

    if (algorithm != NULL) {
        algorithmStr = (*env)->GetStringUTFChars(env, algorithm, NULL);
        if (algorithmStr == NULL) {
            goto cleanup;
        }
    }
    if (parameter != NULL) {
        parameterStr = (*env)->GetStringUTFChars(env, parameter, NULL);
        if (parameterStr == NULL) {
            goto cleanup;
        }
    }
    if (commonName != NULL) {
        commonNameStr = (*env)->GetStringUTFChars(env, commonName, NULL);
        if (commonNameStr == NULL) {
            goto cleanup;
        }
    }

    CLIENT_KEYPAIR_CONFIG config = {
        .algorithm = algorithmStr,
        .parameter = parameterStr,
        .commonName = commonNameStr,
        .validityDays = validityDays > 0 ? (uint32_t)validityDays : 0,
    };

    keyPair = LiGenerateClientKeyPair(&config);
    if (keyPair == NULL) {
        goto cleanup;
    }

    jclass keyPairClass = (*env)->FindClass(env, "com/limelight/nvstream/jni/MoonBridge$ClientKeyPair");
    if (keyPairClass == NULL || (*env)->ExceptionCheck(env)) {
        goto cleanup;
    }

    jmethodID keyPairCtor = (*env)->GetMethodID(env, keyPairClass, "<init>",
                                                "(Ljava/lang/String;Ljava/lang/String;)V");
    if (keyPairCtor == NULL || (*env)->ExceptionCheck(env)) {
        goto cleanup;
    }

    jstring certPemStr = (*env)->NewStringUTF(env, keyPair->clientCertPem);
    if (certPemStr == NULL || (*env)->ExceptionCheck(env)) {
        goto cleanup;
    }

    jstring keyPemStr = (*env)->NewStringUTF(env, keyPair->clientKeyPem);
    if (keyPemStr == NULL || (*env)->ExceptionCheck(env)) {
        goto cleanup;
    }

    result = (*env)->NewObject(env, keyPairClass, keyPairCtor, certPemStr, keyPemStr);

cleanup:
    if (keyPair != NULL) {
        LiFreeClientKeyPair(keyPair);
    }
    if (commonNameStr != NULL) {
        (*env)->ReleaseStringUTFChars(env, commonName, commonNameStr);
    }
    if (parameterStr != NULL) {
        (*env)->ReleaseStringUTFChars(env, parameter, parameterStr);
    }
    if (algorithmStr != NULL) {
        (*env)->ReleaseStringUTFChars(env, algorithm, algorithmStr);
    }
    return result;
}

JNIEXPORT jlong JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_allocatePairingContext(JNIEnv *env, jclass clazz,
                                                                  jstring pin, jstring clientCertPem, jstring clientKeyPem,
                                                                  jstring uniqueId, jstring clientDeviceName, jstring appVersion,
                                                                  jstring expectedServerId, jstring serverAddress, jint httpsPort) {
    const char* pinStr = NULL;
    const char* clientCertPemStr = NULL;
    const char* clientKeyPemStr = NULL;
    const char* uniqueIdStr = NULL;
    const char* clientDeviceNameStr = NULL;
    const char* appVersionStr = NULL;
    const char* expectedServerIdStr = NULL;
    const char* serverAddressStr = NULL;
    PPAIRING_CONTEXT ctx = NULL;

    if (httpsPort < 0 || httpsPort > UINT16_MAX) {
        goto cleanup;
    }

    if (pin != NULL) {
        pinStr = (*env)->GetStringUTFChars(env, pin, NULL);
        if (pinStr == NULL) {
            goto cleanup;
        }
    }
    if (clientCertPem != NULL) {
        clientCertPemStr = (*env)->GetStringUTFChars(env, clientCertPem, NULL);
        if (clientCertPemStr == NULL) {
            goto cleanup;
        }
    }
    if (clientKeyPem != NULL) {
        clientKeyPemStr = (*env)->GetStringUTFChars(env, clientKeyPem, NULL);
        if (clientKeyPemStr == NULL) {
            goto cleanup;
        }
    }
    if (uniqueId != NULL) {
        uniqueIdStr = (*env)->GetStringUTFChars(env, uniqueId, NULL);
        if (uniqueIdStr == NULL) {
            goto cleanup;
        }
    }
    if (clientDeviceName != NULL) {
        clientDeviceNameStr = (*env)->GetStringUTFChars(env, clientDeviceName, NULL);
        if (clientDeviceNameStr == NULL) {
            goto cleanup;
        }
    }
    if (appVersion != NULL) {
        appVersionStr = (*env)->GetStringUTFChars(env, appVersion, NULL);
        if (appVersionStr == NULL) {
            goto cleanup;
        }
    }
    if (expectedServerId != NULL) {
        expectedServerIdStr = (*env)->GetStringUTFChars(env, expectedServerId, NULL);
        if (expectedServerIdStr == NULL) {
            goto cleanup;
        }
    }
    if (serverAddress != NULL) {
        serverAddressStr = (*env)->GetStringUTFChars(env, serverAddress, NULL);
        if (serverAddressStr == NULL) {
            goto cleanup;
        }
    }

    PAIRING_CONFIG config = {
        .pin = pinStr,
        .clientCertPem = clientCertPemStr,
        .clientKeyPem = clientKeyPemStr,
        .uniqueId = uniqueIdStr,
        .clientDeviceName = clientDeviceNameStr,
        .appVersion = appVersionStr,
        .expectedServerId = expectedServerIdStr,
        .serverAddress = serverAddressStr,
        .httpsPort = (uint16_t)httpsPort,
    };

    ctx = LiAllocatePairingContext(&config);

cleanup:
    if (serverAddressStr != NULL) {
        (*env)->ReleaseStringUTFChars(env, serverAddress, serverAddressStr);
    }
    if (expectedServerIdStr != NULL) {
        (*env)->ReleaseStringUTFChars(env, expectedServerId, expectedServerIdStr);
    }
    if (appVersionStr != NULL) {
        (*env)->ReleaseStringUTFChars(env, appVersion, appVersionStr);
    }
    if (clientDeviceNameStr != NULL) {
        (*env)->ReleaseStringUTFChars(env, clientDeviceName, clientDeviceNameStr);
    }
    if (uniqueIdStr != NULL) {
        (*env)->ReleaseStringUTFChars(env, uniqueId, uniqueIdStr);
    }
    if (clientKeyPemStr != NULL) {
        (*env)->ReleaseStringUTFChars(env, clientKeyPem, clientKeyPemStr);
    }
    if (clientCertPemStr != NULL) {
        (*env)->ReleaseStringUTFChars(env, clientCertPem, clientCertPemStr);
    }
    if (pinStr != NULL) {
        (*env)->ReleaseStringUTFChars(env, pin, pinStr);
    }

    return (jlong)(uintptr_t)ctx;
}

JNIEXPORT void JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_freePairingContext(JNIEnv *env, jclass clazz, jlong ctx) {
    LiFreePairingContext((PPAIRING_CONTEXT)(uintptr_t)ctx);
}

JNIEXPORT jobject JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_nextPairingStep(JNIEnv *env, jclass clazz, jlong ctx, jbyteArray prevBody) {
    jbyte* prevBodyBytes = NULL;
    jsize prevBodyLen = 0;
    const uint8_t* prevBodyPtr = NULL;
    PHTTP_REQUEST_DATA reqData = NULL;
    int status;

    if (prevBody != NULL) {
        prevBodyLen = (*env)->GetArrayLength(env, prevBody);
        if (prevBodyLen > 0) {
            prevBodyBytes = (*env)->GetByteArrayElements(env, prevBody, NULL);
            if (prevBodyBytes == NULL) {
                return NULL;
            }
            prevBodyPtr = (const uint8_t*)prevBodyBytes;
        }
    }

    status = LiNextPairingStep((PPAIRING_CONTEXT)(uintptr_t)ctx, &reqData, prevBodyPtr, (size_t)prevBodyLen);

    if (prevBodyBytes != NULL) {
        (*env)->ReleaseByteArrayElements(env, prevBody, prevBodyBytes, JNI_ABORT);
    }

    jclass stepResultClass = (*env)->FindClass(env, "com/limelight/nvstream/jni/MoonBridge$PairingStepResult");
    if (stepResultClass == NULL || (*env)->ExceptionCheck(env)) {
        LiFreeHttpRequestData(reqData);
        return NULL;
    }

    jmethodID stepResultCtor = (*env)->GetMethodID(env, stepResultClass, "<init>",
                                                   "(ILcom/limelight/nvstream/jni/MoonBridge$PairingHttpRequest;)V");
    if (stepResultCtor == NULL || (*env)->ExceptionCheck(env)) {
        LiFreeHttpRequestData(reqData);
        return NULL;
    }

    jobject reqObj = NULL;
    if (status == LI_PS_SEND_REQ && reqData != NULL) {
        jclass httpReqClass = (*env)->FindClass(env, "com/limelight/nvstream/jni/MoonBridge$PairingHttpRequest");
        if (httpReqClass == NULL || (*env)->ExceptionCheck(env)) {
            LiFreeHttpRequestData(reqData);
            return NULL;
        }

        jmethodID httpReqCtor = (*env)->GetMethodID(env, httpReqClass, "<init>",
                                                    "(Ljava/lang/String;Ljava/lang/String;ZLjava/lang/String;JLjava/lang/String;[B)V");
        if (httpReqCtor == NULL || (*env)->ExceptionCheck(env)) {
            LiFreeHttpRequestData(reqData);
            return NULL;
        }

        jstring pathStr = NULL;
        if (reqData->path != NULL) {
            pathStr = (*env)->NewStringUTF(env, reqData->path);
            if (pathStr == NULL || (*env)->ExceptionCheck(env)) {
                LiFreeHttpRequestData(reqData);
                return NULL;
            }
        }

        jstring queryStr = NULL;
        if (reqData->query != NULL) {
            queryStr = (*env)->NewStringUTF(env, reqData->query);
            if (queryStr == NULL || (*env)->ExceptionCheck(env)) {
                LiFreeHttpRequestData(reqData);
                return NULL;
            }
        }

        jstring unverifiedCertStr = NULL;
        if (reqData->unverifiedCertPem != NULL) {
            unverifiedCertStr = (*env)->NewStringUTF(env, reqData->unverifiedCertPem);
            if (unverifiedCertStr == NULL || (*env)->ExceptionCheck(env)) {
                LiFreeHttpRequestData(reqData);
                return NULL;
            }
        }

        jstring contentTypeStr = NULL;
        if (reqData->contentType != NULL) {
            contentTypeStr = (*env)->NewStringUTF(env, reqData->contentType);
            if (contentTypeStr == NULL || (*env)->ExceptionCheck(env)) {
                LiFreeHttpRequestData(reqData);
                return NULL;
            }
        }

        jbyteArray postBodyArr = NULL;
        if (reqData->postBody != NULL) {
            if (reqData->postBodyLength > (size_t)INT32_MAX) {
                LiFreeHttpRequestData(reqData);
                return NULL;
            }
            postBodyArr = (*env)->NewByteArray(env, (jsize)reqData->postBodyLength);
            if (postBodyArr == NULL || (*env)->ExceptionCheck(env)) {
                LiFreeHttpRequestData(reqData);
                return NULL;
            }
            if (reqData->postBodyLength > 0) {
                (*env)->SetByteArrayRegion(env, postBodyArr, 0, (jsize)reqData->postBodyLength,
                                           (const jbyte*)reqData->postBody);
                if ((*env)->ExceptionCheck(env)) {
                    LiFreeHttpRequestData(reqData);
                    return NULL;
                }
            }
        }

        reqObj = (*env)->NewObject(env, httpReqClass, httpReqCtor,
                                   pathStr,
                                   queryStr,
                                   (jboolean)(reqData->useHttps ? JNI_TRUE : JNI_FALSE),
                                   unverifiedCertStr,
                                   (jlong)reqData->timeoutMs,
                                   contentTypeStr,
                                   postBodyArr);
        LiFreeHttpRequestData(reqData);
        if (reqObj == NULL || (*env)->ExceptionCheck(env)) {
            return NULL;
        }
    }
    else if (reqData != NULL) {
        LiFreeHttpRequestData(reqData);
    }

    return (*env)->NewObject(env, stepResultClass, stepResultCtor, (jint)status, reqObj);
}

static jobject createServerIdentityResult(JNIEnv *env, int status, PSERVER_IDENTITY identity) {
    jobject result = NULL;

    jclass resultClass = (*env)->FindClass(env, "com/limelight/nvstream/jni/MoonBridge$ServerIdentityResult");
    if (resultClass == NULL || (*env)->ExceptionCheck(env)) {
        goto cleanup;
    }

    jmethodID resultCtor = (*env)->GetMethodID(env, resultClass, "<init>",
                                               "(ILjava/lang/String;Ljava/lang/String;)V");
    if (resultCtor == NULL || (*env)->ExceptionCheck(env)) {
        goto cleanup;
    }

    jstring serverIdStr = NULL;
    jstring peerCertChainPemStr = NULL;
    if (identity != NULL) {
        if (identity->serverId != NULL) {
            serverIdStr = (*env)->NewStringUTF(env, identity->serverId);
            if (serverIdStr == NULL || (*env)->ExceptionCheck(env)) {
                goto cleanup;
            }
        }
        if (identity->peerCertChainPem != NULL) {
            peerCertChainPemStr = (*env)->NewStringUTF(env, identity->peerCertChainPem);
            if (peerCertChainPemStr == NULL || (*env)->ExceptionCheck(env)) {
                goto cleanup;
            }
        }
    }

    result = (*env)->NewObject(env, resultClass, resultCtor,
                               (jint)status, serverIdStr, peerCertChainPemStr);

cleanup:
    if (identity != NULL) {
        LiFreeServerIdentity(identity);
    }
    return result;
}

JNIEXPORT jobject JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_fetchServerIdentity(JNIEnv *env, jclass clazz,
                                                             jstring address, jint httpsPort, jint timeoutMs,
                                                             jstring clientCertPem, jstring clientKeyPem) {
    const char* addressStr = NULL;
    const char* clientCertPemStr = NULL;
    const char* clientKeyPemStr = NULL;
    PSERVER_IDENTITY identity = NULL;
    int status = LI_SID_FAILED;

    if (address == NULL || httpsPort <= 0 || httpsPort > UINT16_MAX ||
        clientCertPem == NULL || clientKeyPem == NULL) {
        return createServerIdentityResult(env, LI_SID_FAILED, NULL);
    }

    addressStr = (*env)->GetStringUTFChars(env, address, NULL);
    if (addressStr == NULL) {
        goto cleanup;
    }
    clientCertPemStr = (*env)->GetStringUTFChars(env, clientCertPem, NULL);
    if (clientCertPemStr == NULL) {
        goto cleanup;
    }
    clientKeyPemStr = (*env)->GetStringUTFChars(env, clientKeyPem, NULL);
    if (clientKeyPemStr == NULL) {
        goto cleanup;
    }

    SERVER_IDENTITY_CONFIG config = {
        .address = addressStr,
        .httpsPort = (uint16_t)httpsPort,
        .timeoutMs = timeoutMs > 0 ? (uint32_t)timeoutMs : 0,
        .clientCertPem = clientCertPemStr,
        .clientKeyPem = clientKeyPemStr,
    };

    status = LiFetchServerIdentity(&config, &identity);

cleanup:
    if (clientKeyPemStr != NULL) {
        (*env)->ReleaseStringUTFChars(env, clientKeyPem, clientKeyPemStr);
    }
    if (clientCertPemStr != NULL) {
        (*env)->ReleaseStringUTFChars(env, clientCertPem, clientCertPemStr);
    }
    if (addressStr != NULL) {
        (*env)->ReleaseStringUTFChars(env, address, addressStr);
    }

    if ((*env)->ExceptionCheck(env)) {
        if (identity != NULL) {
            LiFreeServerIdentity(identity);
        }
        return NULL;
    }

    return createServerIdentityResult(env, status, identity);
}

JNIEXPORT jobject JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_computeServerIdentityFromCert(JNIEnv *env, jclass clazz,
                                                                       jstring certChainPem, jstring address, jint httpsPort) {
    const char* certChainPemStr = NULL;
    const char* addressStr = NULL;
    PSERVER_IDENTITY identity = NULL;
    int status = LI_SID_FAILED;

    if (certChainPem == NULL || httpsPort < 0 || httpsPort > UINT16_MAX) {
        return createServerIdentityResult(env, LI_SID_FAILED, NULL);
    }

    certChainPemStr = (*env)->GetStringUTFChars(env, certChainPem, NULL);
    if (certChainPemStr == NULL) {
        return NULL;
    }

    if (address != NULL) {
        addressStr = (*env)->GetStringUTFChars(env, address, NULL);
        if (addressStr == NULL) {
            (*env)->ReleaseStringUTFChars(env, certChainPem, certChainPemStr);
            return NULL;
        }
    }

    status = LiComputeServerIdentityFromCert(certChainPemStr,
                                             addressStr,
                                             (uint16_t)httpsPort,
                                             &identity);

    if (addressStr != NULL) {
        (*env)->ReleaseStringUTFChars(env, address, addressStr);
    }
    (*env)->ReleaseStringUTFChars(env, certChainPem, certChainPemStr);

    return createServerIdentityResult(env, status, identity);
}

JNIEXPORT jbyteArray JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_patchH264Sps(JNIEnv *env, jclass clazz,
                                                      jbyteArray spsData, jint spsLength,
                                                      jint levelIdc, jint numRefFrames,
                                                      jint profileIdc, jint flags) {
    if (spsData == NULL || spsLength <= 0 ||
        levelIdc < 0 || levelIdc > 255 ||
        profileIdc < 0 || profileIdc > 255 ||
        numRefFrames < 0) {
        return NULL;
    }

    jsize arrayLen = (*env)->GetArrayLength(env, spsData);
    if (spsLength > arrayLen) {
        return NULL;
    }

    uint8_t* inBuf = (uint8_t*)malloc((size_t)spsLength);
    if (inBuf == NULL) {
        return NULL;
    }

    (*env)->GetByteArrayRegion(env, spsData, 0, spsLength, (jbyte*)inBuf);
    if ((*env)->ExceptionCheck(env)) {
        free(inBuf);
        return NULL;
    }

    h264_sps_patch_config_t config = {
        .level_idc = (uint8_t)levelIdc,
        .profile_idc = (uint8_t)profileIdc,
        .num_ref_frames = numRefFrames,
        .flags = (uint32_t)flags,
    };

    uint8_t* outBuf = NULL;
    size_t outLength = 0;
    int rc = h264_sps_patch(inBuf, (size_t)spsLength, &config, &outBuf, &outLength);
    free(inBuf);

    if (rc != H264_SPS_PATCH_OK || outBuf == NULL || outLength == 0 || outLength > (size_t)INT32_MAX) {
        h264_sps_patch_free(outBuf);
        return NULL;
    }

    jbyteArray result = (*env)->NewByteArray(env, (jsize)outLength);
    if (result == NULL || (*env)->ExceptionCheck(env)) {
        h264_sps_patch_free(outBuf);
        return NULL;
    }

    (*env)->SetByteArrayRegion(env, result, 0, (jsize)outLength, (const jbyte*)outBuf);
    h264_sps_patch_free(outBuf);
    if ((*env)->ExceptionCheck(env)) {
        (*env)->DeleteLocalRef(env, result);
        return NULL;
    }

    return result;
}