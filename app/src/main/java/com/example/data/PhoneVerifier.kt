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
                        Log.w(TAG, "verify failed: ${e.javaClass.simpleName}")
                        onError("مش قادر أبعت الكود دلوقتي — جرّب تاني")
                    }

                    override fun onCodeSent(id: String, token: PhoneAuthProvider.ForceResendingToken) {
                        onCodeSent(id)
                    }
                })
                .build()
            PhoneAuthProvider.verifyPhoneNumber(options)
        } catch (t: Throwable) {
            Log.w(TAG, "send failed: ${t.javaClass.simpleName}")
            onError("مش قادر أبعت الكود دلوقتي — جرّب تاني")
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
}
