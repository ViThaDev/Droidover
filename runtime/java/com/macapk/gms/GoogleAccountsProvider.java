package com.macapk.gms;

import android.accounts.Account;
import android.content.ContentProvider;
import android.os.Bundle;

/** The account lookup used by Google's Android auth client. */
public final class GoogleAccountsProvider extends ContentProvider {
    public static final String AUTHORITY = "com.google.android.gms.auth.accounts";
    public static final String AUTHENTICATOR_PACKAGE = "com.google.android.apps.authenticator2";

    private String callerPackage = AUTHENTICATOR_PACKAGE;

    public boolean isForPackage(String packageName) { return callerPackage.equals(packageName); }

    /** System authorities exist before any guest Application/provider is loaded.
     * The provider is stateless; its real Application context is attached later. */
    public static GoogleAccountsProvider prepareForPackage(String packageName) {
        if (packageName == null || packageName.isBlank()
                || !com.macapk.loader.PlayServices.gmsLayerEnabled()) return null;
        android.content.ContentProvider existing = android.content.ContentProviderRegistry.get(AUTHORITY);
        if (existing instanceof GoogleAccountsProvider provider && provider.isForPackage(packageName)) return provider;
        GoogleAccountsProvider provider = new GoogleAccountsProvider();
        provider.callerPackage = packageName;
        android.content.ContentProviderRegistry.register(AUTHORITY, provider);
        return provider;
    }

    @Override public boolean onCreate() { return true; }

    @Override public Bundle call(String method, String type, Bundle extras) {
        if (!"get_accounts".equals(method)) throw new IllegalArgumentException("Unsupported account provider operation");
        if (!com.macapk.loader.PlayServices.gmsLayerEnabled()) {
            throw new IllegalStateException("Google account service is disabled");
        }
        java.util.List<String> names = GmsStore.currentAccountNames();
        java.util.ArrayList<Account> accounts = new java.util.ArrayList<>();
        if ("com.google".equals(type)) {
            for (String name : names) accounts.add(new Account(name, "com.google"));
        }
        Bundle result = new Bundle();
        result.putParcelableArray("accounts", accounts.toArray(new Account[0]));
        return result;
    }
}
