package com.example.data

import android.app.Activity
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.PhoneAuthCredential
import com.google.firebase.auth.PhoneAuthOptions
import com.google.firebase.auth.PhoneAuthProvider
import java.util.concurrent.TimeUnit

/**
 * Phone verification through Firebase.
 *
 * The number is confirmed once, when the account is created, so the name shown on a call belongs
 * to somebody who really holds that line. Every failure stays a plain Arabic sentence.
 */
object PhoneVerifier {
    private const val TAG = "PhoneVerifier"

    val isAvailable: Boolean
        get() = try {
            FirebaseApp.getInstance() != null
        } catch (_: Throwable) {
            false
        }

    fun sendCode(
        activity: Activity,
        phone: String,
        onCodeSent: (verificationId: String) -> Unit,
        onAutoVerified: () -> Unit,
        onError: (String) -> Unit
    ) {
        try {
            val auth = FirebaseAuth.getInstance()
            val options = PhoneAuthOptions.newBuilder(auth)
                .setPhoneNumber(phone)
                .setTimeout(60L, TimeUnit.SECONDS)
                .setActivity(activity)
                .setCallbacks(object : PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
                    override fun onVerificationCompleted(credential: PhoneAuthCredential) {
                        auth.signInWithCredential(credential)
                            .addOnSuccessListener { onAutoVerified() }
                            .addOnFailureListener { onError("مش قادر أتحقق من الرقم دلوقتي") }
                    }

                    override fun onVerificationFailed(e: com.google.firebase.FirebaseException) {
                        // Keep the real cause visible: the code and message are what tells us whether
                        // it is the API key, the app credential, or the SMS quota.
                        Log.w(TAG, "verify failed: code=" + e.message + " | " + e.localizedMessage, e)
                        onError("تعذر إرسال الكود (" + describe(e) + ")")
                    }

                    override fun onCodeSent(id: String, token: PhoneAuthProvider.ForceResendingToken) {
                        onCodeSent(id)
                    }
                })
                .build()
            PhoneAuthProvider.verifyPhoneNumber(options)
        } catch (t: Throwable) {
            Log.w(TAG, "send failed: " + t.javaClass.simpleName + " | " + t.message, t)
            onError("تعذر إرسال الكود (" + t.javaClass.simpleName + ": " + (t.message ?: "") + ")")
        }
    }

    fun confirmCode(
        verificationId: String,
        code: String,
        onDone: () -> Unit,
        onError: (String) -> Unit
    ) {
        try {
            val credential = PhoneAuthProvider.getCredential(verificationId, code)
            FirebaseAuth.getInstance().signInWithCredential(credential)
                .addOnSuccessListener { onDone() }
                .addOnFailureListener {
                    Log.w(TAG, "code rejected")
                    onError("الكود مش صح — جرّب تاني")
                }
        } catch (t: Throwable) {
            onError("الكود مش صح — جرّب تاني")
        }
    }

    /** Short, readable cause for the screen: the Firebase error code when there is one. */
    private fun describe(e: Throwable): String {
        val message = e.message.orEmpty()
        val known = listOf(
            "API key not valid" to "مفتاح الـAPI",
            "API_KEY_INVALID" to "مفتاح الـAPI",
            "app-not-authorized" to "بصمة التطبيق غير مسجلة",
            "APP_NOT_AUTHORIZED" to "بصمة التطبيق غير مسجلة",
            "quota" to "حد الرسائل",
            "QUOTA_EXCEEDED" to "حد الرسائل",
            "invalid-phone-number" to "الرقم غير صحيح",
            "INVALID_PHONE_NUMBER" to "الرقم غير صحيح",
            "missing-client-identifier" to "تحقق الجهاز",
            "Play Integrity" to "تحقق الجهاز"
        )
        known.firstOrNull { message.contains(it.first, ignoreCase = true) }?.let { return it.second }
        return e.javaClass.simpleName + ": " + message.take(120)
    }
}
