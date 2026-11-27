package com.macapk.gms;

import android.content.Context;
import android.content.ContentProviderRegistry;

/** Shared Google account APIs and narrowly scoped Authenticator SDK adapters. */
public final class GoogleAccountsCompatibility {
    private GoogleAccountsCompatibility() {}

    /** The native broker, rather than Android's absent GMS process, owns this permission. */
    public static boolean requestGoogleAccountsAccess(Context context) {
        if (!hasSharedAccountProvider(context)) throw new SecurityException("Google account service is unavailable for this app");
        if (getAccounts(context).length > 0) return true;
        return ProtectedAccounts.chooseAccount() != null;
    }

    // shortcut: Messages RC03 inlines GoogleAuthUtil.requestGoogleAccountsAccess into this Callable.
    public static Object messagesAccountsAccess(Object callable) throws Throwable {
        Object client = callable.getClass().getField("a").get(callable);
        Context context = (Context)client.getClass().getField("b").get(client);
        return requestGoogleAccountsAccess(context);
    }

    /** Preserve the guest's error handling while reporting only exception types and bytecode sites. */
    public static void logMessagesAccountFailure(Object logger, String message, Throwable failure) throws Throwable {
        reportMessagesAccountFailure(failure);
        try { logger.getClass().getMethod("o", String.class, Throwable.class).invoke(logger, message, failure); }
        catch (java.lang.reflect.InvocationTargetException wrapped) { throw wrapped.getCause(); }
    }

    public static void logMessagesRecoverableFailure(Object logger, Throwable failure) throws Throwable {
        reportMessagesAccountFailure(failure);
        try { logger.getClass().getMethod("k", Throwable.class).invoke(logger, failure); }
        catch (java.lang.reflect.InvocationTargetException wrapped) { throw wrapped.getCause(); }
    }

    private static void reportMessagesAccountFailure(Throwable failure) {
        Object provider = ContentProviderRegistry.get(GoogleAccountsProvider.AUTHORITY);
        if (provider instanceof GoogleAccountsProvider accounts
                && accounts.isForPackage("com.google.android.apps.messaging")) {
            java.util.Set<Throwable> seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
            for (Throwable cause = failure; cause != null && seen.size() < 8 && seen.add(cause); cause = cause.getCause())
                ProtectedAccounts.reportCompatibility("messages-account-load", cause, seen.size());
        }
    }

    /** Observe the guest's own selected-account transition without changing it. */
    public static void messagesSwitchAccount(Object receiver, Object accountId, boolean flag, int mode) throws Throwable {
        Context context = android.app.ActivityThread.currentApplication();
        ProtectedAccounts.reportWebViewProgress(context, "switch_enter");
        try {
            Class<?> idType = Class.forName("ftyo", true, receiver.getClass().getClassLoader());
            receiver.getClass().getMethod("w", idType, boolean.class, int.class).invoke(receiver, accountId, flag, mode);
            ProtectedAccounts.reportWebViewProgress(context, "switch_return");
        } catch (java.lang.reflect.InvocationTargetException wrapped) {
            ProtectedAccounts.reportCompatibility("messages-account-load", wrapped.getCause(), 0);
            throw wrapped.getCause();
        }
    }

    /** Watch completion of the real requirement future; preserve its listener and result. */
    public static void messagesObserveSwitchFuture(Object future, Runnable original, java.util.concurrent.Executor executor) throws Throwable {
        Class<?> type = Class.forName("com.google.common.util.concurrent.ListenableFuture", true, future.getClass().getClassLoader());
        java.lang.reflect.Method listen = type.getMethod("b", Runnable.class, java.util.concurrent.Executor.class);
        try { listen.invoke(future, original, executor); }
        catch (java.lang.reflect.InvocationTargetException wrapped) { throw wrapped.getCause(); }
        Context context = android.app.ActivityThread.currentApplication();
        ProtectedAccounts.reportWebViewProgress(context, "switch_wait");
        try {
            listen.invoke(future, (Runnable)() -> {
                try {
                    ((java.util.concurrent.Future<?>)future).get();
                    ProtectedAccounts.reportWebViewProgress(context, "switch_done");
                } catch (Throwable failure) {
                    Throwable cause = failure instanceof java.util.concurrent.ExecutionException && failure.getCause() != null
                            ? failure.getCause() : failure;
                    ProtectedAccounts.reportWebViewProgress(context, "switch_failed");
                    ProtectedAccounts.reportCompatibility("messages-account-load", cause, 0);
                }
            }, (java.util.concurrent.Executor)Runnable::run);
        } catch (Throwable ignored) { }
    }

    /** Original Audit.API Task. Mode 1 acknowledges delivery; mode 2 may
     * acknowledge verified durable storage and schedule a real upload. */
    public static Object recordConsent(Object client, Object request) throws Throwable {
        ClassLoader loader = client.getClass().getClassLoader();
        Class<?> completionType = Class.forName("bst", true, loader);
        Object completion = completionType.getConstructor().newInstance();
        Object task = completionType.getField("a").get(completion);
        Thread worker = new Thread(() -> {
            try {
                Context context = (Context)client.getClass().getField("a").get(client);
                if (context == null || !GoogleAccountsProvider.AUTHENTICATOR_PACKAGE.equals(context.getPackageName())
                        || !com.macapk.loader.PlayServices.gmsLayerEnabled()
                        || request == null || !request.getClass().getName().equals("chd"))
                    throw new SecurityException("Google consent service is unavailable");
                Class<?> type = request.getClass();
                int mode = type.getField("a").getInt(request), component = type.getField("b").getInt(request);
                byte[][] records = (byte[][])type.getField("d").get(request);
                if ((mode != 1 && mode != 2) || component != 234 || records == null || records.length != 1
                        || records[0] == null || records[0].length == 0 || records[0].length > AuditRecordClient.MAX_RECORD)
                    throw new IllegalArgumentException("Unsupported consent request");
                String id = AuditRecordClient.actor(records[0]);
                String account = null;
                for (String name : GmsStore.currentAccountNames()) if (id.equals(GmsStore.accountData(name, "accountId"))) {
                    if (account != null) throw new SecurityException("Ambiguous consent account");
                    account = name;
                }
                if (account == null) throw new SecurityException("Google consent account is unavailable");
                int result = ProtectedAccounts.recordConsent(account, mode, component, records,
                        (byte[])type.getField("e").get(request), (byte[])type.getField("f").get(request));
                Class<?> status = Class.forName("com.google.android.gms.common.api.Status", true, loader);
                Object delivered = status.getConstructor(int.class, String.class, android.app.PendingIntent.class,
                        Class.forName("clg", true, loader)).newInstance(result, null, null, null);
                completionType.getMethod("c", Object.class).invoke(completion, delivered);
                ProtectedAccounts.reportCompatibility("authenticator-consent", null, 1);
            } catch (Throwable failure) {
                Throwable cause = failure instanceof java.lang.reflect.InvocationTargetException ? failure.getCause() : failure;
                ProtectedAccounts.reportCompatibility("authenticator-consent", cause, 0);
                try { completionType.getMethod("b", Exception.class).invoke(completion,
                        cause instanceof Exception ? cause : new IllegalStateException("Consent delivery failed")); }
                catch (ReflectiveOperationException impossible) { throw new IllegalStateException(impossible); }
            }
        }, "macapk-consent");
        worker.setDaemon(true); worker.start();
        return task;
    }

    private static boolean validTokenScope(Context context, String scope) {
        if (scope == null) return false;
        if (scope.startsWith("oauth2:") && scope.length() > 7) return true;
        return context != null && "com.google.android.apps.messaging".equals(context.getPackageName())
                && ("weblogin:url=https://messages.google.com".equals(scope)
                    || "weblogin:url=https%3A%2F%2Fmessages.google.com".equals(scope));
    }

    /** Standard GoogleAuthUtil token path. The native broker
     * authenticates the process, checks account/scope approval, and supplies
     * the verified APK identity; Bundle values cannot override that identity. */
    public static Object getTokenData(Context context, android.accounts.Account account, String scope,
            android.os.Bundle options, long timeout, java.util.concurrent.Executor executor) throws Throwable {
        if (!hasSharedAccountProvider(context))
            throw new SecurityException("Google account service is unavailable");
        if (account == null || !"com.google".equals(account.type)
                || !GmsStore.currentAccountNames().contains(account.name))
            throw new SecurityException("Google account is unavailable");
        if (!validTokenScope(context, scope))
            throw new IllegalArgumentException("Unsupported Google token scope");
        // The observed Authenticator sync request passes null. Add options only
        // when their semantics are implemented, rather than silently ignoring them.
        if (options != null && !options.isEmpty())
            throw new IllegalArgumentException("Unsupported Google token options");
        java.util.Map<String, String> response = ProtectedAccounts.token(account.name, scope,
                false, false, null, null);
        return tokenData(context.getClassLoader(), response);
    }

    /** Retain the guest's own TokenData class and Google's absolute expiry.
     * Missing tokens and malformed responses must never become success. */
    static Object tokenData(ClassLoader loader, java.util.Map<String, String> response) throws Exception {
        String token = response == null ? null : response.get("Auth");
        if (token == null || token.isEmpty())
            throw new android.accounts.AuthenticatorException("Google did not return an access token");
        Long expiry = null;
        String rawExpiry = response.get("Expiry");
        if (rawExpiry != null) {
            try { expiry = Long.valueOf(rawExpiry); }
            catch (NumberFormatException invalid) {
                throw new android.accounts.AuthenticatorException("Invalid Google token expiry");
            }
            if (expiry <= System.currentTimeMillis() / 1000)
                throw new android.accounts.AuthenticatorException("Google access token has expired");
        }
        String granted = response.get("grantedScopes");
        java.util.List<String> scopes = granted == null || granted.isBlank() ? null
                : java.util.List.of(granted.trim().split("\\s+"));
        return Class.forName("com.google.android.gms.auth.TokenData", true, loader)
                .getConstructor(int.class, String.class, Long.class, boolean.class,
                        boolean.class, java.util.List.class, String.class)
                .newInstance(1, token, expiry, false, false, scopes, null);
    }

    /** Observe the app's own selectable-account update without altering it. */
    public static void updateSelectableAccounts(Object model, Object accounts) throws Throwable {
        try {
            model.getClass().getMethod("h", Class.forName("hel", true, model.getClass().getClassLoader()))
                    .invoke(model, accounts);
            ProtectedAccounts.reportCompatibility("authenticator-selectable", null,
                    ((java.util.Collection<?>)accounts).size());
        } catch (java.lang.reflect.InvocationTargetException wrapped) {
            ProtectedAccounts.reportCompatibility("authenticator-selectable", wrapped.getCause(), 0);
            throw wrapped.getCause();
        }
    }

    /** The fallback People provider enumerates device profiles, including those
     * already present in TikTok's selectable model. Such overlaps must not
     * shadow selectable rows as deactivated. Never add an account to that model. */
    public static java.util.List<?> unavailableProfiles(java.util.List<?> profiles, Object state) throws Throwable {
        ClassLoader loader = state.getClass().getClassLoader();
        java.util.List<?> selectable;
        try {
            selectable = (java.util.List<?>)Class.forName("ehv", true, loader).getMethod("d").invoke(state);
        } catch (java.lang.reflect.InvocationTargetException wrapped) { throw wrapped.getCause(); }
        java.util.HashSet<String> available = new java.util.HashSet<>();
        Class<?> entryType = Class.forName("ehs", true, loader);
        Class<?> ownerType = Class.forName("ehr", true, loader);
        for (Object entry : selectable) {
            Object owner = entryType.getField("a").get(entry);
            String email = (String)ownerType.getField("c").get(owner);
            if (email != null && !email.isEmpty()) available.add(email);
        }
        java.util.ArrayList<Object> remaining = new java.util.ArrayList<>();
        for (Object owner : profiles) {
            String email = (String)ownerType.getField("c").get(owner);
            if (!available.contains(email)) remaining.add(owner);
        }
        return remaining;
    }

    public static void updateAccountMenu(Object menu, Object state, Object capabilities, Object options,
            java.util.List<?> actions, Object cards, java.util.List<?> profiles, int defaults) throws Throwable {
        ClassLoader loader = menu.getClass().getClassLoader();
        Class<?> menuType = Class.forName("dtj", true, loader);
        if ((defaults & 1) != 0) {
            java.lang.reflect.Field stateField = menuType.getDeclaredField("b");
            stateField.setAccessible(true);
            state = stateField.get(menu);
        }
        if ((defaults & 32) != 0) {
            java.lang.reflect.Field profilesField = menuType.getDeclaredField("g");
            profilesField.setAccessible(true);
            profiles = (java.util.List<?>)profilesField.get(menu);
        }
        profiles = unavailableProfiles(profiles, state);
        java.lang.reflect.Method original = menuType.getDeclaredMethod("a", menuType,
                Class.forName("ehv", true, loader), Class.forName("jfr", true, loader),
                Class.forName("jhu", true, loader), java.util.List.class,
                Class.forName("dvt", true, loader), java.util.List.class, int.class);
        original.setAccessible(true);
        try { original.invoke(null, menu, state, capabilities, options, actions, cards, profiles, defaults & ~33); }
        catch (java.lang.reflect.InvocationTargetException wrapped) { throw wrapped.getCause(); }
    }

    /** GoogleAuthUtil.getAccountId: use only the ID returned by Google for a
     * visible broker account. This is identity lookup, not token issuance. */
    public static String accountIdFromName(Context context, String accountName) {
        if (!hasSharedAccountProvider(context))
            throw new SecurityException("Google account service is unavailable");
        if (accountName == null || accountName.isEmpty())
            throw new IllegalArgumentException("Account name is required");
        for (String name : GmsStore.currentAccountNames()) {
            if (!name.equals(accountName)) continue;
            String id = GmsStore.accountData(name, "accountId");
            if (id == null || id.isEmpty()) throw new IllegalStateException("Google account ID is unavailable");
            if (GoogleAccountsProvider.AUTHENTICATOR_PACKAGE.equals(context.getPackageName()))
                ProtectedAccounts.reportCompatibility("authenticator-account-id", null, 1);
            return id;
        }
        throw new IllegalStateException("Google account is unavailable");
    }

    /** Use the app's own sign-in Intent factory, rather than interpreting a
     * broker account grant as activation inside the app's account repository. */
    public static android.content.Intent signInIntent(Context context) throws Exception {
        if (context == null || !GoogleAccountsProvider.AUTHENTICATOR_PACKAGE.equals(context.getPackageName()))
            throw new SecurityException("Unsupported sign-in caller");
        ClassLoader loader = context.getClassLoader();
        Class<?> factoryType = Class.forName("fze", true, loader);
        Object factory = factoryType.getConstructor(Context.class).newInstance(context);
        Object pending;
        try {
            pending = factoryType.getMethod("a", Class.forName("ftk", true, loader)).invoke(factory, new Object[]{null});
        } catch (java.lang.reflect.InvocationTargetException wrapped) {
            Throwable cause = wrapped.getCause();
            if (cause instanceof Exception) throw (Exception)cause;
            throw new IllegalStateException("Sign-in entry point failed", cause);
        }
        Object result = ((java.util.concurrent.Future<?>)pending).get(3, java.util.concurrent.TimeUnit.SECONDS);
        if (!(result instanceof android.content.Intent)) throw new IllegalStateException("Invalid sign-in entry point");
        android.content.Intent intent = (android.content.Intent)result;
        android.content.ComponentName component = intent.getComponent();
        if (component == null || !context.getPackageName().equals(component.getPackageName())
                || !"com.google.apps.tiktok.account.ui.onegoogle.expresssignin.selector.ExpressSignInActivity".equals(component.getClassName()))
            throw new SecurityException("Unexpected sign-in activity");
        return intent;
    }

    private static String visibleAccountNameFromId(String accountId) {
        String matched = null;
        if (accountId != null && !accountId.isEmpty()) {
            for (String name : GmsStore.currentAccountNames()) {
                if (!accountId.equals(GmsStore.accountData(name, "accountId"))) continue;
                if (matched != null) throw new IllegalStateException("Ambiguous Google account ID");
                matched = name;
            }
        }
        return matched;
    }

    /** Authenticator 7.2 AccountDataService: resolve only an existing, visible
     * Google-returned ID. Keep the bundled Task type and asynchronous contract. */
    public static Object accountNameFromId(Object client, String accountId) throws Throwable {
        ClassLoader loader = client.getClass().getClassLoader();
        Class<?> completionType = Class.forName("bst", true, loader);
        Object completion = completionType.getConstructor().newInstance();
        Object task = completionType.getField("a").get(completion);
        Thread worker = new Thread(() -> {
            try {
                Context context = (Context) client.getClass().getField("a").get(client);
                if (context == null || !GoogleAccountsProvider.AUTHENTICATOR_PACKAGE.equals(context.getPackageName())
                        || !com.macapk.loader.PlayServices.gmsLayerEnabled())
                    throw new SecurityException("Google account service is unavailable");
                String matched = visibleAccountNameFromId(accountId);
                if (matched == null) {
                    Class<?> status = Class.forName("com.google.android.gms.common.api.Status", true, loader);
                    Object invalidAccount = status.getConstructor(int.class, String.class,
                            android.app.PendingIntent.class, Class.forName("clg", true, loader))
                            .newInstance(5, "Google account is not available", null, null);
                    throw (Exception) Class.forName("cmm", true, loader).getConstructor(status).newInstance(invalidAccount);
                }
                completionType.getMethod("c", Object.class).invoke(completion, matched);
                ProtectedAccounts.reportCompatibility("authenticator-account-id", null, 1);
            } catch (Throwable failure) {
                Throwable cause = failure instanceof java.lang.reflect.InvocationTargetException
                        ? failure.getCause() : failure;
                ProtectedAccounts.reportCompatibility("authenticator-account-id", cause, 0);
                try { completionType.getMethod("b", Exception.class).invoke(completion,
                        cause instanceof Exception ? cause : new IllegalStateException("Account lookup failed", cause)); }
                catch (ReflectiveOperationException impossible) { throw new IllegalStateException(impossible); }
            }
        }, "macapk-account-id");
        worker.setDaemon(true);
        worker.start();
        return task;
    }

    /** AccountDataService lookup for the Messages SDK, using only broker-approved Google IDs. */
    public static Object messagesAccountNameFromId(Object client, String accountId) throws Throwable {
        ClassLoader loader = client.getClass().getClassLoader();
        Class<?> completionType = Class.forName("emfy", true, loader);
        Object completion = completionType.getConstructor().newInstance();
        Object task = completionType.getField("a").get(completion);
        Thread worker = new Thread(() -> {
            try {
                Context context = (Context)client.getClass().getField("c").get(client);
                if (!hasSharedAccountProvider(context)) throw new SecurityException("Google account service is unavailable");
                String matched = visibleAccountNameFromId(accountId);
                if (matched == null) {
                    Class<?> status = Class.forName("com.google.android.gms.common.api.Status", true, loader);
                    Object invalid = status.getConstructor(int.class, String.class, android.app.PendingIntent.class,
                            Class.forName("com.google.android.gms.common.ConnectionResult", true, loader))
                            .newInstance(5, null, null, null);
                    throw (Exception)Class.forName("ejwc", true, loader).getMethod("a", status).invoke(null, invalid);
                }
                completionType.getMethod("b", Object.class).invoke(completion, matched);
                ProtectedAccounts.reportCompatibility("messages-account-load", null, 1);
            } catch (Throwable failure) {
                Throwable cause = failure instanceof java.lang.reflect.InvocationTargetException ? failure.getCause() : failure;
                ProtectedAccounts.reportCompatibility("messages-account-load", cause, 0);
                try { completionType.getMethod("a", Exception.class).invoke(completion,
                        cause instanceof Exception ? cause : new IllegalStateException("Account lookup failed", cause)); }
                catch (ReflectiveOperationException impossible) { throw new IllegalStateException(impossible); }
            }
        }, "macapk-account-id");
        worker.setDaemon(true); worker.start();
        return task;
    }

    /** Observe failed bundled futures without changing their result or message. */
    public static boolean completeFailure(Object future, Throwable failure) throws Throwable {
        Throwable cause = failure;
        for (int depth = 0; cause != null && cause.getCause() != null && depth < 8; depth++) cause = cause.getCause();
        ProtectedAccounts.reportCompatibility("authenticator-task-error", cause, 0);
        try {
            java.lang.reflect.Method setter = future.getClass().getMethod("p", Throwable.class);
            setter.setAccessible(true);
            return (Boolean)setter.invoke(future, failure);
        } catch (java.lang.reflect.InvocationTargetException wrapped) { throw wrapped.getCause(); }
    }

    private static final java.util.concurrent.ConcurrentHashMap<String,org.json.JSONObject> profileMetadata = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.concurrent.ThreadPoolExecutor photoWorkers = new java.util.concurrent.ThreadPoolExecutor(
        2,2,0L,java.util.concurrent.TimeUnit.MILLISECONDS,new java.util.concurrent.ArrayBlockingQueue<>(32),
        task->{Thread thread=new Thread(task,"Mac.apk-profile-photo");thread.setDaemon(true);return thread;});
    /** Original People avatar API returns a nullable Bitmap in the app's own hvi ABI. */
    public static Object profilePhoto(Object repository,String account,int size) throws Throwable {
        ClassLoader loader=repository.getClass().getClassLoader();
        Class<?> futureType=Class.forName("hvi",true,loader);
        var completion=new java.util.concurrent.CompletableFuture<android.graphics.Bitmap>();
        Object future=java.lang.reflect.Proxy.newProxyInstance(loader,new Class<?>[]{futureType},(proxy,method,args)->{
            switch(method.getName()) {
                case "c": completion.whenComplete((value,error)->((java.util.concurrent.Executor)args[1]).execute((Runnable)args[0]));return null;
                case "get": return args==null || args.length==0?completion.get():completion.get((Long)args[0],(java.util.concurrent.TimeUnit)args[1]);
                case "cancel": return completion.cancel((Boolean)args[0]);
                case "isCancelled": return completion.isCancelled();
                case "isDone": return completion.isDone();
                case "equals": return proxy==args[0];
                case "hashCode": return System.identityHashCode(proxy);
                case "toString": return "Protected profile photo future";
                default: throw new UnsupportedOperationException("Unsupported profile future operation");
            }
        });
        Runnable work=()->{
            try {
                var contextField=repository.getClass().getDeclaredField("c");contextField.setAccessible(true);
                Context context=(Context)contextField.get(repository);
                if(!GoogleAccountsProvider.AUTHENTICATOR_PACKAGE.equals(context.getPackageName()))throw new SecurityException("Unsupported profile caller");
                org.json.JSONObject profile=ProtectedAccounts.profilePhoto(account);
                if(profileMetadata.size()>=32)profileMetadata.clear();
                org.json.JSONObject metadata=new org.json.JSONObject();
                for(String key:new String[]{"name","given_name","family_name"})if(profile.has(key))metadata.put(key,profile.getString(key));
                profileMetadata.put(account,metadata);
                String encoded=profile.optString("image","");android.graphics.Bitmap bitmap=null;
                if(!encoded.isEmpty()) {
                    byte[] image=java.util.Base64.getDecoder().decode(encoded);
                    if(image.length>262144)throw new SecurityException("Profile photo is too large");
                    android.graphics.BitmapFactory.Options options=new android.graphics.BitmapFactory.Options();options.inJustDecodeBounds=true;
                    android.graphics.BitmapFactory.decodeByteArray(image,0,image.length,options);
                    if(options.outWidth<=0 || options.outHeight<=0 || options.outWidth>1024 || options.outHeight>1024)
                        throw new SecurityException("Profile photo dimensions invalid");
                    bitmap=android.graphics.BitmapFactory.decodeByteArray(image,0,image.length);
                    if(bitmap==null)throw new IllegalStateException("Profile photo could not be decoded");
                }
                completion.complete(bitmap);
                ProtectedAccounts.reportCompatibility("authenticator-avatar",null,bitmap==null?0:1);
            }catch(Throwable failure){completion.completeExceptionally(failure);ProtectedAccounts.reportCompatibility("authenticator-avatar",failure,0);}
        };
        try{photoWorkers.execute(work);}catch(java.util.concurrent.RejectedExecutionException busy){completion.completeExceptionally(new IllegalStateException("Profile photo queue is busy"));}
        return future;
    }

    /** Messages' original GoogleOwner model, backed by the same approved metadata as Authenticator. */
    public static Object messagesProfiles(Object repository) throws Throwable {
        ClassLoader loader = repository.getClass().getClassLoader();
        Class<?> futures = Class.forName("gdlo", true, loader);
        try {
            java.lang.reflect.Field field = repository.getClass().getDeclaredField("d");
            field.setAccessible(true);
            Context context = (Context)field.get(repository);
            if (!hasSharedAccountProvider(context) || !"com.google.android.apps.messaging".equals(context.getPackageName()))
                throw new SecurityException("Google account service is unavailable for this app");
            Class<?> model = Class.forName("fjek", true, loader);
            Class<?> builderType = Class.forName("fjea", true, loader);
            java.util.ArrayList<Object> entries = new java.util.ArrayList<>();
            for (String name : GmsStore.currentAccountNames()) {
                Object builder = model.getMethod("m").invoke(null);
                builderType.getMethod("b", String.class).invoke(builder, name);
                org.json.JSONObject metadata = profileMetadata.get(name);
                if (metadata != null) {
                    for (String[] mapping : new String[][]{{"a", "name"}, {"b", "given_name"}, {"c", "family_name"}}) {
                        String value = metadata.optString(mapping[1], "");
                        if (!value.isEmpty()) builderType.getField(mapping[0]).set(builder, value);
                    }
                }
                String id = GmsStore.accountData(name, "accountId");
                boolean hasId = id != null && !id.isEmpty();
                if (hasId) builderType.getField("d").set(builder, id);
                builderType.getMethod("h", boolean.class).invoke(builder, hasId);
                // A service capability is not evidence of a paid Google One membership.
                builderType.getMethod("g", boolean.class).invoke(builder, false);
                entries.add(builderType.getMethod("a").invoke(builder));
            }
            Object list = Class.forName("fykd", true, loader).getMethod("n", java.util.Collection.class).invoke(null, entries);
            ProtectedAccounts.reportCompatibility("messages-account-load", null, entries.size());
            return futures.getMethod("i", Object.class).invoke(null, list);
        } catch (Throwable failure) {
            Throwable cause = failure instanceof java.lang.reflect.InvocationTargetException ? failure.getCause() : failure;
            ProtectedAccounts.reportCompatibility("messages-account-load", cause, 0);
            return futures.getMethod("h", Throwable.class).invoke(null, cause);
        }
    }

    /** Messages' owner avatar loader returns a nullable Bitmap future when remote avatar bytes are absent. */
    public static Object messagesAvatar(Object repository, String account) throws Throwable {
        ClassLoader loader = repository.getClass().getClassLoader();
        Class<?> futures = Class.forName("gdlo", true, loader);
        try {
            java.lang.reflect.Field field = repository.getClass().getDeclaredField("d");
            field.setAccessible(true);
            Context context = (Context)field.get(repository);
            if (!hasSharedAccountProvider(context) || !"com.google.android.apps.messaging".equals(context.getPackageName()))
                throw new SecurityException("Google account service is unavailable for this app");
            if (account == null || account.isEmpty() || !GmsStore.currentAccountNames().contains(account))
                throw new IllegalStateException("Google account is unavailable");
            return futures.getMethod("i", Object.class).invoke(null, new Object[]{null});
        } catch (Throwable failure) {
            Throwable cause = failure instanceof java.lang.reflect.InvocationTargetException ? failure.getCause() : failure;
            return futures.getMethod("h", Throwable.class).invoke(null, cause);
        }
    }

    public static android.content.Intent messagesRecoveryIntent(Object failure) throws Throwable {
        if (failure instanceof Throwable cause) reportMessagesAccountFailure(cause);
        try { return (android.content.Intent)failure.getClass().getMethod("a").invoke(failure); }
        catch (java.lang.reflect.InvocationTargetException wrapped) { throw wrapped.getCause(); }
    }

    /** Authenticator's account repository can display email-only entries when
     * People profile metadata is unavailable. Return its own model/future types. */
    public static Object profiles(Object repository) throws Throwable {
        ClassLoader loader = repository.getClass().getClassLoader();
        Class<?> futures = Class.forName("hnu", true, loader);
        try {
            java.lang.reflect.Field contextField = repository.getClass().getDeclaredField("c");
            contextField.setAccessible(true);
            Context context = (Context) contextField.get(repository);
            if (!GoogleAccountsProvider.AUTHENTICATOR_PACKAGE.equals(context.getPackageName())
                    || !com.macapk.loader.PlayServices.gmsLayerEnabled()) {
                throw new IllegalStateException("Google account service is unavailable");
            }
            Class<?> model = Class.forName("ega", true, loader);
            Class<?> builderType = Class.forName("efz", true, loader);
            java.util.ArrayList<Object> entries = new java.util.ArrayList<>();
            int eligible = 0;
            for (String name : GmsStore.currentAccountNames()) {
                Object builder = model.getMethod("a").invoke(null);
                builderType.getMethod("b", String.class).invoke(builder, name);
                org.json.JSONObject remoteProfile=profileMetadata.get(name);
                if(remoteProfile!=null) {
                    for(String[] field:new String[][]{{"a","name"},{"b","given_name"},{"c","family_name"}}) {
                        String value=remoteProfile.optString(field[1],"");
                        if(!value.isEmpty())builderType.getField(field[0]).set(builder,value);
                    }
                }
                boolean googleOne = GoogleAuthenticator.hasFeatures(new android.accounts.Account(name, "com.google"),
                        new String[]{"service_googleone"});
                if (googleOne) eligible++;
                // efz.d sets GoogleOwner.isG1User (paid membership), not
                // AccountManager's service_googleone capability. The saved
                // service list contains no verified subscription information.
                // Keep the email-only fallback's membership flag unset/false.
                builderType.getMethod("d", boolean.class).invoke(builder, false);
                // TikTok's account repository uses GoogleOwner.obfuscatedGaiaId
                // to identify a selectable Google account. Preserve only the
                // ID actually returned by Google at sign-in; never derive it
                // from an email or claim missing remote metadata is present.
                String accountId = GmsStore.accountData(name, "accountId");
                boolean hasId = accountId != null && !accountId.isEmpty();
                if (hasId) builderType.getField("d").set(builder, accountId);
                builderType.getMethod("e", boolean.class).invoke(builder, hasId);
                entries.add(builderType.getMethod("a").invoke(builder));
            }
            ProtectedAccounts.reportCompatibility("authenticator-profiles", null, entries.size());
            ProtectedAccounts.reportCompatibility("authenticator-features", null, eligible);
            Object list = futures.getMethod("ac", java.util.Collection.class).invoke(null, entries);
            return futures.getMethod("aJ", Object.class).invoke(null, list);
        } catch (Throwable error) {
            Throwable cause = error instanceof java.lang.reflect.InvocationTargetException
                    ? ((java.lang.reflect.InvocationTargetException) error).getCause() : error;
            ProtectedAccounts.reportCompatibility("authenticator-profiles", cause, 0);
            return futures.getMethod("aI", Throwable.class).invoke(null, cause);
        }
    }

    private static boolean hasSharedAccountProvider(Context context) {
        return context != null && com.macapk.loader.PlayServices.gmsLayerEnabled()
                && ContentProviderRegistry.get(GoogleAccountsProvider.AUTHORITY) instanceof GoogleAccountsProvider provider
                && provider.isForPackage(context.getPackageName());
    }

    /** Enumerate only the accounts approved by the broker for this app's identity. */
    public static android.accounts.Account[] getAccounts(Context context) {
        if (context == null || !com.macapk.loader.PlayServices.gmsLayerEnabled()
                || !(ContentProviderRegistry.get(GoogleAccountsProvider.AUTHORITY) instanceof GoogleAccountsProvider provider)
                || !provider.isForPackage(context.getPackageName()))
            throw new SecurityException("Google account service is unavailable for this app");
        return (android.accounts.Account[]) provider.call("get_accounts", "com.google", null)
                .getParcelableArray("accounts");
    }

    public static void check(Context context, int version) throws Throwable {
        if (context != null && GoogleAccountsProvider.AUTHENTICATOR_PACKAGE.equals(context.getPackageName())
                && com.macapk.loader.PlayServices.gmsLayerEnabled()
                && ContentProviderRegistry.get(GoogleAccountsProvider.AUTHORITY) instanceof GoogleAccountsProvider) {
            return;
        }
        // Preserve the exact original check for all other callers and when the provider is unavailable.
        try {
            Class<?> original = Class.forName("cmd", true, context.getClassLoader());
            original.getMethod("c", Context.class, int.class).invoke(null, context, version);
        } catch (java.lang.reflect.InvocationTargetException e) {
            throw e.getCause();
        }
    }

    public static android.accounts.Account[] getAccountsWithFeatures(Context context, String[] features) throws Throwable {
        if (!hasSharedAccountProvider(context)) throw new SecurityException("Google account service is unavailable for this app");
        java.util.ArrayList<android.accounts.Account> result = new java.util.ArrayList<>();
        for (String name : GmsStore.currentAccountNames()) {
            android.accounts.Account account = new android.accounts.Account(name, "com.google");
            if (GoogleAuthenticator.hasFeatures(account, features)) result.add(account);
        }
        com.macapk.loader.NativeLog.i("Mac.apk.GoogleAccounts", "feature-filtered account lookup completed: "
                + result.size() + " match(es), " + (features == null ? 0 : features.length) + " feature(s)");
        ProtectedAccounts.reportCompatibility("authenticator-features", null, result.size());
        return result.toArray(new android.accounts.Account[0]);
    }
}
