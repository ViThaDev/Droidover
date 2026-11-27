package com.macapk.gms;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

/** The narrow Android Settings entry points used by Authenticator's Google menu. */
public final class GoogleAccountSettingsActivity extends Activity {
    public static Intent route(Context caller, Intent request) {
        if (caller == null || request == null || request.getComponent() != null
                || request.getPackage() != null
                || !GoogleAccountsProvider.AUTHENTICATOR_PACKAGE.equals(caller.getPackageName())) return null;
        String action = request.getAction();
        if (!android.provider.Settings.ACTION_ADD_ACCOUNT.equals(action)
                && !android.provider.Settings.ACTION_SYNC_SETTINGS.equals(action)) return null;
        if (android.provider.Settings.ACTION_ADD_ACCOUNT.equals(action)) {
            String[] types = request.getStringArrayExtra("account_types");
            if (types == null || types.length != 1 || !"com.google".equals(types[0])) return null;
        }
        return new Intent(request).setClass(caller, GoogleAccountSettingsActivity.class);
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (!GoogleAccountsProvider.AUTHENTICATOR_PACKAGE.equals(getPackageName())) { finish(); return; }
        if (android.provider.Settings.ACTION_SYNC_SETTINGS.equals(getIntent().getAction())) {
            new AlertDialog.Builder(this).setTitle("Google sync")
                    .setMessage("Google Authenticator sign-in and code sync have not yet been verified in Mac.apk.")
                    .setPositiveButton("Close", (dialog, which) -> finish())
                    .setOnCancelListener(dialog -> finish()).show();
            return;
        }
        new Thread(() -> {
            try {
                String account = ProtectedAccounts.chooseAccount();
                if (account != null) android.accounts.AccountManager.notifyGoogleAccountsChanged();
                Intent signIn = account == null ? null : GoogleAccountsCompatibility.signInIntent(this);
                runOnUiThread(() -> {
                    if (signIn != null) {
                        try { startActivity(signIn); }
                        catch (RuntimeException failure) { showFailure(failure); return; }
                    }
                    // The app's own selector activates the account. A broker
                    // grant alone is not a successful application sign-in.
                    finish();
                });
            } catch (Exception failure) {
                runOnUiThread(() -> showFailure(failure));
            }
        }, "macapk-account-settings").start();
    }

    private void showFailure(Exception failure) {
                ProtectedAccounts.reportCompatibility("authenticator-click-error", failure, 0);
                new AlertDialog.Builder(this).setTitle("Account sign-in failed")
                        .setMessage("Mac.apk could not open Authenticator's sign-in screen. Your saved login has been kept.")
                        .setPositiveButton("Close", (dialog, which) -> finish()).show();
    }
}
