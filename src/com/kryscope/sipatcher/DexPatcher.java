package com.kryscope.sipatcher;

import com.android.tools.smali.dexlib2.Opcode;
import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.dexlib2.base.BaseMethodParameter;
import com.android.tools.smali.dexlib2.base.reference.BaseReference;
import com.android.tools.smali.dexlib2.base.reference.BaseStringReference;
import com.android.tools.smali.dexlib2.builder.BuilderInstruction;
import com.android.tools.smali.dexlib2.builder.BuilderTryBlock;
import com.android.tools.smali.dexlib2.builder.Label;
import com.android.tools.smali.dexlib2.builder.MethodLocation;
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation;
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction10x;
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction11n;
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction11x;
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction21c;
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction21s;
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction21t;
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction22c;
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction31c;
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction35c;
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction3rc;
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction45cc;
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction4rcc;
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile;
import com.android.tools.smali.dexlib2.iface.ClassDef;
import com.android.tools.smali.dexlib2.iface.Field;
import com.android.tools.smali.dexlib2.iface.Method;
import com.android.tools.smali.dexlib2.iface.MethodImplementation;
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import com.android.tools.smali.dexlib2.iface.reference.Reference;
import com.android.tools.smali.dexlib2.iface.reference.TypeReference;
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference;
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference;
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableTypeReference;
import com.android.tools.smali.dexlib2.immutable.value.ImmutableEncodedValueFactory;
import com.android.tools.smali.dexlib2.writer.builder.BuilderField;
import com.android.tools.smali.dexlib2.writer.builder.BuilderMethod;
import com.android.tools.smali.dexlib2.writer.builder.DexBuilder;
import com.android.tools.smali.dexlib2.writer.io.FileDataStore;
import com.google.common.collect.ImmutableSet;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;

/**
 * Rewrites Samsung Internet DEX files using dexlib2 so SIX add-ons, Chrome Web Store
 * downloads (--enable-download-webstore), automatic Web Store desktop UA, and local
 * CRX/ZIP installation work on unrooted non-Samsung Android devices across updates.
 */
public final class DexPatcher {
    public enum Status {
        PATCHED,
        ALREADY_PATCHED,
        SKIPPED
    }

    public static final class Result {
        public final Status status;
        public final int patchedCount;
        public final String message;
        public final byte[] data;

        public Result(Status status, int patchedCount, String message, byte[] data) {
            this.status = status;
            this.patchedCount = patchedCount;
            this.message = message;
            this.data = data;
        }
    }

    private static final String TYPE_SIX_STATUS =
            "Lcom/sec/android/app/sbrowser/common/extensions/SixStatus;";
    private static final String TYPE_CMD_LINE =
            "Lcom/sec/android/app/sbrowser/init/SBrowserCommandLine;";
    private static final String TYPE_GLOBAL_CFG =
            "Lcom/sec/android/app/sbrowser/extensions/SixGlobalConfigFetcher;";
    private static final String TYPE_SIX_PREF_MGR =
            "Lcom/sec/android/app/sbrowser/extensions/SixPreferencesManager;";
    private static final String PREFIX_SIX_PREF_INNER =
            "Lcom/sec/android/app/sbrowser/extensions/SixPreferencesManager$";
    private static final String TYPE_EXT_ACTIVITY =
            "Lcom/sec/android/app/sbrowser/extensions/ExtensionsActivity;";
    private static final String TYPE_LOAD_URL_PARAMS =
            "Lorg/chromium/content_public/browser/LoadUrlParams;";
    private static final String TYPE_SIX_APP_DATA_COMMON =
            "Lcom/sec/android/app/sbrowser/common/extensions/SixAppDataCommon;";
    private static final String TYPE_SIX_DETAILS_FRAG =
            "Lcom/sec/android/app/sbrowser/extensions/SixDetailsFragment;";
    private static final String TYPE_SIX_PKG_UPDATER =
            "Lcom/sec/android/app/sbrowser/extensions/SixPkgUpdater;";
    private static final String TYPE_WEBAUTHN_MODE_PROVIDER =
            "Lorg/chromium/components/webauthn/WebauthnModeProvider;";
    private static final String TYPE_CREDMAN_SUPPORT_PROVIDER =
            "Lorg/chromium/components/webauthn/cred_man/CredManSupportProvider;";
    private static final String TYPE_SASDK_BROWSER_UTIL =
            "Lcom/osp/app/signin/sasdk/browser/BrowserUtil;";
    private static final String TYPE_SIX_CLIENT_SERVICE =
            "Lcom/sec/terrace/browser/extensions/SixClientService;";
    private static final String TYPE_EXT_HELPER =
            "Lcom/kryscope/sbrowser/ExtHelper;";

    private static final String REF_IS_GED =
            "Lcom/sec/android/app/sbrowser/common/device/GEDUtils;->isGED()Z";
    private static final String REF_IS_INSTALLED_APP =
            "Lcom/sec/android/app/sbrowser/common/utils/PackageManagerUtils;->isInstalledApplication(Landroid/content/Context;Ljava/lang/String;)Z";

    private DexPatcher() {}

    public static boolean hasExtHelper(byte[] dexBytes) {
        DexBackedDexFile dex = new DexBackedDexFile(dexBytes, 0);
        int n = dex.classSection.size();
        for (int i = 0; i < n; i++) {
            ClassDef c = (ClassDef) dex.classSection.get(i);
            if (TYPE_EXT_HELPER.equals(c.getType())) {
                return true;
            }
        }
        return false;
    }

    public static Result patch(byte[] dexBytes) throws IOException {
        DexBackedDexFile dex = new DexBackedDexFile(dexBytes, 0);
        int classCount = dex.classSection.size();
        boolean hasTargets = false;
        for (int i = 0; i < classCount; i++) {
            ClassDef c = (ClassDef) dex.classSection.get(i);
            String t = c.getType();
            if (isTargetClass(t)) {
                hasTargets = true;
                break;
            }
        }
        if (!hasTargets) {
            return new Result(Status.SKIPPED, 0, "No target classes in DEX", dexBytes);
        }

        DexBuilder builder = new DexBuilder(dex.opcodes);
        int patchedSites = 0;
        for (int i = 0; i < classCount; i++) {
            ClassDef c = (ClassDef) dex.classSection.get(i);
            String t = c.getType();
            boolean isTarget = isTargetClass(t);

            ArrayList<BuilderField> fields = new ArrayList<>();
            for (Object obj : c.getStaticFields()) {
                fields.add(internField(builder, (Field) obj));
            }
            for (Object obj : c.getInstanceFields()) {
                fields.add(internField(builder, (Field) obj));
            }

            ArrayList<BuilderMethod> methods = new ArrayList<>();
            patchedSites += processMethods(builder, c.getDirectMethods(), t, isTarget, methods);
            patchedSites += processMethods(builder, c.getVirtualMethods(), t, isTarget, methods);

            if (t.equals(TYPE_EXT_ACTIVITY) && !hasMethod(methods, "onActivityResult", 3)) {
                methods.add(buildExtensionsOnActivityResult(builder, c.getSuperclass()));
                patchedSites++;
            }

            builder.internClassDef(
                    c.getType(),
                    c.getAccessFlags(),
                    c.getSuperclass(),
                    c.getInterfaces(),
                    c.getSourceFile(),
                    ImmutableSet.copyOf(c.getAnnotations()),
                    fields,
                    methods);
        }

        if (patchedSites == 0) {
            return new Result(Status.ALREADY_PATCHED, 0, "Target methods already patched", dexBytes);
        }

        File tmp = File.createTempFile("sipatcher_", ".dex");
        try {
            builder.writeTo(new FileDataStore(tmp));
            byte[] out = readFileBytes(tmp);
            return new Result(Status.PATCHED, patchedSites, "Patched " + patchedSites + " site(s)", out);
        } finally {
            tmp.delete();
        }
    }

    private static boolean isTargetClass(String t) {
        return t.equals(TYPE_SIX_STATUS)
                || t.equals(TYPE_CMD_LINE)
                || t.equals(TYPE_GLOBAL_CFG)
                || t.equals(TYPE_SIX_PREF_MGR)
                || t.startsWith(PREFIX_SIX_PREF_INNER)
                || t.equals(TYPE_EXT_ACTIVITY)
                || t.equals(TYPE_LOAD_URL_PARAMS)
                || t.equals(TYPE_SIX_APP_DATA_COMMON)
                || t.equals(TYPE_SIX_DETAILS_FRAG)
                || t.equals(TYPE_SIX_PKG_UPDATER)
                || t.equals(TYPE_WEBAUTHN_MODE_PROVIDER)
                || t.equals(TYPE_CREDMAN_SUPPORT_PROVIDER)
                || t.equals(TYPE_SASDK_BROWSER_UTIL)
                || t.equals(TYPE_SIX_CLIENT_SERVICE);
    }

    private static boolean hasMethod(ArrayList<BuilderMethod> methods, String name, int paramCount) {
        for (BuilderMethod m : methods) {
            if (name.equals(m.getName()) && m.getParameters().size() == paramCount) {
                return true;
            }
        }
        return false;
    }

    private static BuilderMethod buildExtensionsOnActivityResult(DexBuilder builder, String superClass) {
        Opcodes ops = builder.opcodes;
        Reference mHandle = builder.internReference(new ImmutableMethodReference(
                TYPE_EXT_HELPER,
                "handleActivityResult",
                Arrays.asList("Landroid/app/Activity;", "I", "I", "Landroid/content/Intent;"),
                "Z"));
        Reference mSuper = builder.internReference(new ImmutableMethodReference(
                superClass,
                "onActivityResult",
                Arrays.asList("I", "I", "Landroid/content/Intent;"),
                "V"));

        Label doneLabel = new Label();
        MutableMethodImplementation mi = new MutableMethodImplementation(5);
        ArrayList locs = mi.instructionList;
        MethodLocation sentinel = (MethodLocation) locs.remove(locs.size() - 1);

        BuilderInstruction i0 = new BuilderInstruction35c(Opcode.INVOKE_STATIC, 4, 1, 2, 3, 4, 0, mHandle);
        BuilderInstruction i1 = new BuilderInstruction11x(0, op(ops, "move-result"));
        BuilderInstruction i2 = new BuilderInstruction21t(op(ops, "if-nez"), 0, doneLabel);
        BuilderInstruction i3 = new BuilderInstruction35c(op(ops, "invoke-super"), 4, 1, 2, 3, 4, 0, mSuper);
        BuilderInstruction i4 = new BuilderInstruction10x(op(ops, "return-void"));

        java.util.List<BuilderInstruction> list = Arrays.asList(i0, i1, i2, i3, i4);
        int addr = 0;
        for (int i = 0; i < list.size(); i++) {
            BuilderInstruction insn = list.get(i);
            MethodLocation loc = new MethodLocation(null, addr, i);
            loc.instruction = insn;
            insn.location = loc;
            if (i == 4) {
                doneLabel.location = loc;
                if (loc.labels.items == null) loc.labels.items = new ArrayList();
                loc.labels.items.add(doneLabel);
            }
            locs.add(loc);
            addr += insn.getCodeUnits();
        }
        sentinel.codeAddress = addr;
        sentinel.index = list.size();
        locs.add(sentinel);
        mi.fixInstructions = true;

        java.util.List<BaseMethodParameter> params = Arrays.asList(
                simpleParam("I"), simpleParam("I"), simpleParam("Landroid/content/Intent;"));
        return builder.internMethod(
                TYPE_EXT_ACTIVITY,
                "onActivityResult",
                params,
                "V",
                4, // protected
                ImmutableSet.copyOf(Collections.emptySet()),
                Collections.emptySet(),
                mi);
    }

    private static BaseMethodParameter simpleParam(final String type) {
        return new BaseMethodParameter() {
            @Override public java.util.Set<? extends com.android.tools.smali.dexlib2.iface.Annotation> getAnnotations() { return Collections.emptySet(); }
            @Override public String getType() { return type; }
            @Override public String getName() { return null; }
        };
    }

    private static BuilderField internField(DexBuilder builder, Field f) {
        return builder.internField(
                f.getDefiningClass(),
                f.getName(),
                f.getType(),
                f.getAccessFlags(),
                f.getInitialValue() == null ? null : ImmutableEncodedValueFactory.of(f.getInitialValue()),
                ImmutableSet.copyOf(f.getAnnotations()),
                f.getHiddenApiRestrictions());
    }

    private static int processMethods(
            DexBuilder builder,
            Iterable<? extends Method> ms,
            String clsType,
            boolean isTargetClass,
            ArrayList<BuilderMethod> out) {
        int count = 0;
        for (Method m : ms) {
            MethodImplementation origImpl = m.getImplementation();
            MutableMethodImplementation mImpl = null;
            if (origImpl != null) {
                PatchOutcome outcome = isTargetClass
                        ? tryPatchMethod(builder, clsType, m, origImpl)
                        : null;
                if (outcome != null) {
                    mImpl = outcome.impl;
                    count += outcome.patched;
                } else {
                    mImpl = internImpl(builder, new MutableMethodImplementation(origImpl));
                }
            }
            out.add(builder.internMethod(
                    m.getDefiningClass(),
                    m.getName(),
                    new ArrayList<>(m.getParameters()),
                    m.getReturnType(),
                    m.getAccessFlags(),
                    ImmutableSet.copyOf(m.getAnnotations()),
                    m.getHiddenApiRestrictions(),
                    mImpl));
        }
        return count;
    }

    private static final class PatchOutcome {
        final MutableMethodImplementation impl;
        final int patched;
        PatchOutcome(MutableMethodImplementation impl, int patched) {
            this.impl = impl;
            this.patched = patched;
        }
    }

    private static PatchOutcome tryPatchMethod(
            DexBuilder builder, String clsType, Method m, MethodImplementation origImpl) {
        String name = m.getName();
        String ret = m.getReturnType();

        // 1. SixStatus.isEnabled(...) -> GEDUtils.isGED() = false
        if (clsType.equals(TYPE_SIX_STATUS) && name.equals("isEnabled") && ret.equals("Z")) {
            MutableMethodImplementation mi = internImpl(builder, new MutableMethodImplementation(origImpl));
            int n = replaceBoolCall(builder.opcodes, mi, REF_IS_GED, false);
            return new PatchOutcome(mi, n);
        }

        // 2. SBrowserCommandLine.initialize()V -> drop use-ged-feature AND always append enable-download-webstore
        if (clsType.equals(TYPE_CMD_LINE) && name.equals("initialize") && ret.equals("V")
                && m.getParameterTypes().isEmpty()) {
            MutableMethodImplementation mi = internImpl(builder, new MutableMethodImplementation(origImpl));
            int n = replaceBoolCall(builder.opcodes, mi, REF_IS_GED, false);
            if (!methodContainsString(origImpl, "enable-download-webstore")) {
                prependAppendSwitch(builder, mi, "enable-download-webstore");
                n++;
            }
            return n > 0 ? new PatchOutcome(mi, 1) : null;
        }

        // 3. SixStatus.isSupportedByConfig()Z -> return true
        if (clsType.equals(TYPE_SIX_STATUS) && name.equals("isSupportedByConfig") && ret.equals("Z")
                && m.getParameterTypes().isEmpty()) {
            if (isAlreadyReturnTrue(origImpl)) return null;
            return new PatchOutcome(buildReturnTrue(builder.opcodes, 2), 1);
        }

        // 4. SixGlobalConfigFetcher.isSupportedByConfig(Context)Z -> return true
        if (clsType.equals(TYPE_GLOBAL_CFG) && name.equals("isSupportedByConfig") && ret.equals("Z")
                && m.getParameterTypes().size() == 1) {
            if (isAlreadyReturnTrue(origImpl)) return null;
            return new PatchOutcome(buildReturnTrue(builder.opcodes, 2), 1);
        }

        // 5. SixPreferencesManager.updateMoreAddOnsButton()V -> Galaxy Store check = true
        if (clsType.equals(TYPE_SIX_PREF_MGR) && name.equals("updateMoreAddOnsButton") && ret.equals("V")) {
            MutableMethodImplementation mi = internImpl(builder, new MutableMethodImplementation(origImpl));
            int n = replaceBoolCall(builder.opcodes, mi, REF_IS_INSTALLED_APP, true);
            return new PatchOutcome(mi, n);
        }

        // 6. SixPreferencesManager$*.onClick(View)V with "samsungapps://CategoryList/" -> ExtHelper.onMoreAddOnsClick(view)
        if (clsType.startsWith(PREFIX_SIX_PREF_INNER) && name.equals("onClick") && ret.equals("V")
                && m.getParameterTypes().size() == 1
                && methodContainsString(origImpl, "samsungapps://CategoryList/")) {
            return new PatchOutcome(buildMoreAddOnsOnClick(builder), 1);
        }

        // 7. LoadUrlParams.getUserAgentOverrideOption()I -> ExtHelper.resolveUaOverride(mUaOverrideOption, mUrl)
        if (clsType.equals(TYPE_LOAD_URL_PARAMS) && name.equals("getUserAgentOverrideOption") && ret.equals("I")
                && m.getParameterTypes().isEmpty()) {
            if (methodCallsExtHelper(origImpl)) return null;
            return new PatchOutcome(buildGetUaOverride(builder), 1);
        }

        // 8. SixAppDataCommon.isCrxOnlyExt()Z -> include "3rd_party" so manual CRX/ZIP can be toggled
        if (clsType.equals(TYPE_SIX_APP_DATA_COMMON) && name.equals("isCrxOnlyExt") && ret.equals("Z")
                && m.getParameterTypes().isEmpty()) {
            if (methodContainsString(origImpl, "3rd_party")) return null;
            return new PatchOutcome(buildIsCrxOnlyExt(builder), 1);
        }

        // 9. SixDetailsFragment.updateUninstallBtnIfNeeded()V -> allow Uninstall for all CRX-only (incl. 3rd_party)
        if (clsType.equals(TYPE_SIX_DETAILS_FRAG) && name.equals("updateUninstallBtnIfNeeded") && ret.equals("V")
                && m.getParameterTypes().isEmpty()) {
            MutableMethodImplementation mi = internImpl(builder, new MutableMethodImplementation(origImpl));
            int n = replaceMethodCall(builder, mi,
                    TYPE_SIX_APP_DATA_COMMON + "->isFromWebStore()Z",
                    TYPE_SIX_APP_DATA_COMMON, "isCrxOnlyExt", "Z");
            return n > 0 ? new PatchOutcome(mi, n) : null;
        }

        // 9b. SixPkgUpdater.copyCrxFromSixPackage(String, Context)String -> direct APK assets/*.crx read
        if (clsType.equals(TYPE_SIX_PKG_UPDATER) && name.equals("copyCrxFromSixPackage")
                && ret.equals("Ljava/lang/String;") && m.getParameterTypes().size() == 2) {
            if (methodCallsExtHelper(origImpl)) return null;
            return new PatchOutcome(buildCopyCrxDirect(builder), 1);
        }

        // 10. WebauthnModeProvider -> force CHROME_3PP_ENABLED (4) so Passkey & Conditional Mediation work like Chrome
        if (clsType.equals(TYPE_WEBAUTHN_MODE_PROVIDER)) {
            if (name.equals("getGlobalWebauthnMode") && ret.equals("I") && m.getParameterTypes().isEmpty()) {
                if (isAlreadyReturnInt(origImpl, 4)) return null;
                return new PatchOutcome(buildReturnInt(builder.opcodes, 2, 4), 1);
            }
            if (name.equals("getWebauthnMode") && ret.equals("I") && m.getParameterTypes().size() == 1) {
                if (isAlreadyReturnInt(origImpl, 4)) return null;
                return new PatchOutcome(buildReturnInt(builder.opcodes, 3, 4), 1);
            }
            if (name.equals("isChrome") && ret.equals("Z") && m.getParameterTypes().size() == 1) {
                if (isAlreadyReturnTrue(origImpl)) return null;
                return new PatchOutcome(buildReturnTrue(builder.opcodes, 2), 1);
            }
        }

        // 11. CredManSupportProvider.getCredManSupport()I -> force FULL_UNLESS_INAPPLICABLE (1) via Android CredentialManager
        if (clsType.equals(TYPE_CREDMAN_SUPPORT_PROVIDER)
                && name.equals("getCredManSupport") && ret.equals("I") && m.getParameterTypes().isEmpty()) {
            if (isAlreadyReturnInt(origImpl, 1)) return null;
            return new PatchOutcome(buildReturnInt(builder.opcodes, 1, 1), 1);
        }

        // 12. SaSDK BrowserUtil.createBrowser(...) -> route Samsung Account OAuth via Chrome Custom Tab if installed
        if (clsType.equals(TYPE_SASDK_BROWSER_UTIL) && name.equals("createBrowser")
                && m.getParameterTypes().size() == 3) {
            MutableMethodImplementation mi = internImpl(builder, new MutableMethodImplementation(origImpl));
            int n = replaceMethodCallWithArg(builder, mi,
                    "Landroid/content/Context;->getPackageName()Ljava/lang/String;",
                    TYPE_EXT_HELPER, "resolveSaSdkBrowser",
                    Collections.singletonList("Landroid/content/Context;"), "Ljava/lang/String;");
            return n > 0 ? new PatchOutcome(mi, n) : null;
        }

        // 13. SixClientService.onStart(String, J)V -> ExtHelper.bindExClientService(...) with in-process fallback
        if (clsType.equals(TYPE_SIX_CLIENT_SERVICE) && name.equals("onStart")
                && m.getParameterTypes().size() == 2) {
            MutableMethodImplementation mi = internImpl(builder, new MutableMethodImplementation(origImpl));
            int n = replaceMethodCallWithArg(builder, mi,
                    "Landroid/content/Context;->bindService(Landroid/content/Intent;Landroid/content/ServiceConnection;I)Z",
                    TYPE_EXT_HELPER, "bindExClientService",
                    Arrays.asList(
                            "Landroid/content/Context;",
                            "Landroid/content/Intent;",
                            "Landroid/content/ServiceConnection;",
                            "I"),
                    "Z");
            return n > 0 ? new PatchOutcome(mi, n) : null;
        }

        return null;
    }

    private static Opcode op(Opcodes ops, String name) {
        Opcode o = (Opcode) ops.opcodesByName.get(name);
        if (o == null) throw new IllegalStateException("Missing opcode: " + name);
        return o;
    }

    private static int replaceBoolCall(
            Opcodes ops, MutableMethodImplementation mi, String targetMethodRef, boolean constVal) {
        Opcode opMoveResult = op(ops, "move-result");
        Opcode opConst4 = op(ops, "const/4");
        Opcode opConst16 = op(ops, "const/16");
        ArrayList locs = mi.instructionList;
        int patched = 0;
        for (int i = 0; i < locs.size() - 1; i++) {
            BuilderInstruction insn = ((MethodLocation) locs.get(i)).instruction;
            if (insn == null || !(insn instanceof ReferenceInstruction)) continue;
            if (!insn.opcode.name.startsWith("invoke-")) continue;
            String refStr = ((ReferenceInstruction) insn).getReference().toString();
            if (!refStr.equals(targetMethodRef)) continue;

            BuilderInstruction next = ((MethodLocation) locs.get(i + 1)).instruction;
            if (next != null && next.opcode == opMoveResult) {
                int reg = ((OneRegisterInstruction) next).getRegisterA();
                BuilderInstruction constInsn = (reg <= 15)
                        ? new BuilderInstruction11n(opConst4, reg, constVal ? 1 : 0)
                        : new BuilderInstruction21s(opConst16, reg, constVal ? 1 : 0);
                mi.replaceInstruction(i, constInsn);
                mi.replaceInstruction(i + 1, new BuilderInstruction10x(Opcode.NOP));
                patched++;
            }
        }
        return patched;
    }

    private static int replaceMethodCall(
            DexBuilder builder, MutableMethodImplementation mi,
            String oldRefStr, String newDefClass, String newName, String newRet) {
        return replaceMethodCallWithArg(builder, mi, oldRefStr, newDefClass, newName, Collections.emptyList(), newRet);
    }

    private static int replaceMethodCallWithArg(
            DexBuilder builder, MutableMethodImplementation mi,
            String oldRefStr, String newDefClass, String newName,
            java.util.List<String> newParams, String newRet) {
        Reference newRef = builder.internReference(new ImmutableMethodReference(
                newDefClass, newName, newParams, newRet));
        ArrayList locs = mi.instructionList;
        int patched = 0;
        for (int i = 0; i < locs.size(); i++) {
            BuilderInstruction insn = ((MethodLocation) locs.get(i)).instruction;
            if (insn instanceof BuilderInstruction35c) {
                BuilderInstruction35c x = (BuilderInstruction35c) insn;
                if (x.getReference().toString().equals(oldRefStr)) {
                    Opcode newOp = newParams.isEmpty() ? x.opcode : Opcode.INVOKE_STATIC;
                    mi.replaceInstruction(i, new BuilderInstruction35c(
                            newOp, x.registerCount, x.registerC, x.registerD,
                            x.registerE, x.registerF, x.registerG, newRef));
                    patched++;
                }
            }
        }
        return patched;
    }

    @SuppressWarnings("unchecked")
    private static void prependAppendSwitch(DexBuilder builder, MutableMethodImplementation mi, String sw) {
        Reference strRef = internStr(builder, sw);
        Reference appSwRef = builder.internReference(new ImmutableMethodReference(
                "Lcom/sec/terrace/TerraceCommandLine;",
                "appendSwitch",
                Collections.singletonList("Ljava/lang/String;"),
                "V"));
        BuilderInstruction cInsn = new BuilderInstruction21c(Opcode.CONST_STRING, 0, strRef);
        BuilderInstruction iInsn = new BuilderInstruction35c(Opcode.INVOKE_STATIC, 1, 0, 0, 0, 0, 0, appSwRef);

        ArrayList locs = mi.instructionList;
        MethodLocation l0 = new MethodLocation(null, 0, 0);
        l0.instruction = cInsn;
        cInsn.location = l0;
        MethodLocation l1 = new MethodLocation(null, 2, 1);
        l1.instruction = iInsn;
        iInsn.location = l1;

        locs.add(0, l0);
        locs.add(1, l1);
        for (int i = 0; i < locs.size(); i++) {
            ((MethodLocation) locs.get(i)).index = i;
        }
        mi.fixInstructions = true;
    }

    private static boolean methodContainsString(MethodImplementation impl, String needle) {
        for (Object obj : impl.getInstructions()) {
            if (obj instanceof ReferenceInstruction) {
                Reference r = ((ReferenceInstruction) obj).getReference();
                if (r instanceof BaseStringReference && r.toString().contains(needle)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean methodCallsExtHelper(MethodImplementation impl) {
        for (Object obj : impl.getInstructions()) {
            if (obj instanceof ReferenceInstruction) {
                if (((ReferenceInstruction) obj).getReference().toString().contains("ExtHelper")) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isAlreadyReturnTrue(MethodImplementation impl) {
        return isAlreadyReturnInt(impl, 1);
    }

    private static boolean isAlreadyReturnInt(MethodImplementation impl, int expected) {
        int count = 0;
        boolean firstMatches = false;
        for (Object obj : impl.getInstructions()) {
            if (count == 0 && obj instanceof com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction) {
                firstMatches = ((com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction) obj).getNarrowLiteral() == expected;
            }
            count++;
            if (count > 2) return false;
        }
        return count == 2 && firstMatches;
    }

    private static MutableMethodImplementation buildReturnTrue(Opcodes ops, int regCount) {
        return buildReturnInt(ops, regCount, 1);
    }

    private static MutableMethodImplementation buildReturnInt(Opcodes ops, int regCount, int val) {
        return fromInstructions(regCount, Arrays.asList(
                new BuilderInstruction11n(op(ops, "const/4"), 0, val),
                new BuilderInstruction11x(0, op(ops, "return"))
        ));
    }

    private static MutableMethodImplementation buildCopyCrxDirect(DexBuilder builder) {
        Opcodes ops = builder.opcodes;
        Reference mCopy = builder.internReference(new ImmutableMethodReference(
                TYPE_EXT_HELPER,
                "copyCrxFromSixPackageDirect",
                Arrays.asList("Ljava/lang/String;", "Landroid/content/Context;"),
                "Ljava/lang/String;"));
        // Instance method: 3 regs (v0=scratch/ret, p0=v1=this, p1=v2=pkgName, p2=v3=ctx -> regCount=4)
        return fromInstructions(4, Arrays.asList(
                new BuilderInstruction35c(Opcode.INVOKE_STATIC, 2, 2, 3, 0, 0, 0, mCopy),
                new BuilderInstruction11x(0, op(ops, "move-result-object")),
                new BuilderInstruction11x(0, op(ops, "return-object"))
        ));
    }

    private static MutableMethodImplementation buildMoreAddOnsOnClick(DexBuilder builder) {
        Reference mRef = builder.internReference(new ImmutableMethodReference(
                TYPE_EXT_HELPER,
                "onMoreAddOnsClick",
                Collections.singletonList("Landroid/view/View;"),
                "V"));
        return fromInstructions(2, Arrays.asList(
                new BuilderInstruction35c(Opcode.INVOKE_STATIC, 1, 1, 0, 0, 0, 0, mRef),
                new BuilderInstruction10x(op(builder.opcodes, "return-void"))
        ));
    }

    private static MutableMethodImplementation buildGetUaOverride(DexBuilder builder) {
        Opcodes ops = builder.opcodes;
        Reference fOpt = builder.internReference(new ImmutableFieldReference(
                TYPE_LOAD_URL_PARAMS, "mUaOverrideOption", "I"));
        Reference fUrl = builder.internReference(new ImmutableFieldReference(
                TYPE_LOAD_URL_PARAMS, "mUrl", "Ljava/lang/String;"));
        Reference mResolve = builder.internReference(new ImmutableMethodReference(
                TYPE_EXT_HELPER,
                "resolveUaOverride",
                Arrays.asList("I", "Ljava/lang/String;"),
                "I"));
        return fromInstructions(3, Arrays.asList(
                new BuilderInstruction22c(op(ops, "iget"), 0, 2, fOpt),
                new BuilderInstruction22c(op(ops, "iget-object"), 1, 2, fUrl),
                new BuilderInstruction35c(Opcode.INVOKE_STATIC, 2, 0, 1, 0, 0, 0, mResolve),
                new BuilderInstruction11x(0, op(ops, "move-result")),
                new BuilderInstruction11x(0, op(ops, "return"))
        ));
    }

    @SuppressWarnings("unchecked")
    private static MutableMethodImplementation buildIsCrxOnlyExt(DexBuilder builder) {
        Opcodes ops = builder.opcodes;
        Opcode opMoveResult = op(ops, "move-result");
        Opcode opIfNez = op(ops, "if-nez");
        Reference fInstallSource = builder.internReference(new ImmutableFieldReference(
                TYPE_SIX_APP_DATA_COMMON, "mInstallSource", "Ljava/lang/String;"));
        Reference mStrEquals = builder.internReference(new ImmutableMethodReference(
                "Ljava/lang/String;", "equals", Collections.singletonList("Ljava/lang/Object;"), "Z"));
        Reference mIsFromWebStore = builder.internReference(new ImmutableMethodReference(
                TYPE_SIX_APP_DATA_COMMON, "isFromWebStore", Collections.emptyList(), "Z"));
        Reference mIsDefaultExt = builder.internReference(new ImmutableMethodReference(
                TYPE_SIX_APP_DATA_COMMON, "isDefaultExt", Collections.emptyList(), "Z"));

        Opcode opInvokeVirtual = op(ops, "invoke-virtual");
        Label retTrue = new Label();
        java.util.List<BuilderInstruction> insns = Arrays.asList(
                new BuilderInstruction21c(Opcode.CONST_STRING, 0, internStr(builder, "no_six_pkg")),
                new BuilderInstruction22c(op(ops, "iget-object"), 1, 2, fInstallSource),
                new BuilderInstruction35c(opInvokeVirtual, 2, 0, 1, 0, 0, 0, mStrEquals),
                new BuilderInstruction11x(0, opMoveResult),
                new BuilderInstruction21t(opIfNez, 0, retTrue),
                new BuilderInstruction21c(Opcode.CONST_STRING, 0, internStr(builder, "3rd_party")),
                new BuilderInstruction35c(opInvokeVirtual, 2, 0, 1, 0, 0, 0, mStrEquals),
                new BuilderInstruction11x(0, opMoveResult),
                new BuilderInstruction21t(opIfNez, 0, retTrue),
                new BuilderInstruction35c(opInvokeVirtual, 1, 2, 0, 0, 0, 0, mIsFromWebStore),
                new BuilderInstruction11x(0, opMoveResult),
                new BuilderInstruction21t(opIfNez, 0, retTrue),
                new BuilderInstruction35c(opInvokeVirtual, 1, 2, 0, 0, 0, 0, mIsDefaultExt),
                new BuilderInstruction11x(0, opMoveResult),
                new BuilderInstruction21t(opIfNez, 0, retTrue),
                new BuilderInstruction11n(op(ops, "const/4"), 0, 0),
                new BuilderInstruction11x(0, op(ops, "return")),
                new BuilderInstruction11n(op(ops, "const/4"), 0, 1),
                new BuilderInstruction11x(0, op(ops, "return"))
        );

        MutableMethodImplementation mi = new MutableMethodImplementation(3);
        ArrayList locs = mi.instructionList;
        MethodLocation sentinel = (MethodLocation) locs.remove(locs.size() - 1);
        int addr = 0;
        for (int i = 0; i < insns.size(); i++) {
            BuilderInstruction insn = insns.get(i);
            MethodLocation loc = new MethodLocation(null, addr, i);
            loc.instruction = insn;
            insn.location = loc;
            if (i == 17) {
                retTrue.location = loc;
                if (loc.labels.items == null) loc.labels.items = new ArrayList();
                loc.labels.items.add(retTrue);
            }
            locs.add(loc);
            addr += insn.getCodeUnits();
        }
        sentinel.codeAddress = addr;
        sentinel.index = insns.size();
        locs.add(sentinel);
        mi.fixInstructions = true;
        return mi;
    }

    @SuppressWarnings("unchecked")
    private static MutableMethodImplementation fromInstructions(
            int regCount, java.util.List<BuilderInstruction> insns) {
        MutableMethodImplementation mi = new MutableMethodImplementation(regCount);
        ArrayList locs = mi.instructionList;
        MethodLocation sentinel = (MethodLocation) locs.remove(locs.size() - 1);
        int addr = 0;
        for (int i = 0; i < insns.size(); i++) {
            BuilderInstruction insn = insns.get(i);
            MethodLocation loc = new MethodLocation(null, addr, i);
            loc.instruction = insn;
            insn.location = loc;
            locs.add(loc);
            addr += insn.getCodeUnits();
        }
        sentinel.codeAddress = addr;
        sentinel.index = insns.size();
        locs.add(sentinel);
        mi.fixInstructions = false;
        return mi;
    }

    private static Reference internStr(DexBuilder builder, final String s) {
        return builder.internReference(new BaseStringReference() {
            @Override
            public String getString() {
                return s;
            }
        });
    }

    private static Reference internRef(DexBuilder b, Reference ref) {
        if (ref == null) return null;
        return b.internReference((BaseReference) ref);
    }

    @SuppressWarnings("unchecked")
    private static MutableMethodImplementation internImpl(DexBuilder b, MutableMethodImplementation m) {
        ArrayList locs = m.instructionList;
        for (int i = 0; i < locs.size(); i++) {
            MethodLocation loc = (MethodLocation) locs.get(i);
            BuilderInstruction insn = loc.instruction;
            if (insn == null) continue;
            if (insn instanceof BuilderInstruction21c) {
                BuilderInstruction21c x = (BuilderInstruction21c) insn;
                m.replaceInstruction(i, new BuilderInstruction21c(x.opcode, x.registerA, internRef(b, x.reference)));
            } else if (insn instanceof BuilderInstruction22c) {
                BuilderInstruction22c x = (BuilderInstruction22c) insn;
                m.replaceInstruction(i, new BuilderInstruction22c(x.opcode, x.registerA, x.registerB, internRef(b, x.reference)));
            } else if (insn instanceof BuilderInstruction31c) {
                BuilderInstruction31c x = (BuilderInstruction31c) insn;
                m.replaceInstruction(i, new BuilderInstruction31c(x.opcode, x.registerA, internRef(b, x.reference)));
            } else if (insn instanceof BuilderInstruction35c) {
                BuilderInstruction35c x = (BuilderInstruction35c) insn;
                m.replaceInstruction(i, new BuilderInstruction35c(x.opcode, x.registerCount, x.registerC, x.registerD, x.registerE, x.registerF, x.registerG, internRef(b, x.reference)));
            } else if (insn instanceof BuilderInstruction3rc) {
                BuilderInstruction3rc x = (BuilderInstruction3rc) insn;
                m.replaceInstruction(i, new BuilderInstruction3rc(x.opcode, x.startRegister, x.registerCount, internRef(b, x.reference)));
            } else if (insn instanceof BuilderInstruction45cc) {
                BuilderInstruction45cc x = (BuilderInstruction45cc) insn;
                m.replaceInstruction(i, new BuilderInstruction45cc(x.opcode, x.registerCount, x.registerC, x.registerD, x.registerE, x.registerF, x.registerG, internRef(b, x.reference), internRef(b, x.reference2)));
            } else if (insn instanceof BuilderInstruction4rcc) {
                BuilderInstruction4rcc x = (BuilderInstruction4rcc) insn;
                m.replaceInstruction(i, new BuilderInstruction4rcc(x.opcode, x.startRegister, x.registerCount, internRef(b, x.reference), internRef(b, x.reference2)));
            }
        }
        ArrayList tbs = m.tryBlocks;
        for (int i = 0; i < tbs.size(); i++) {
            BuilderTryBlock tb = (BuilderTryBlock) tbs.get(i);
            String ex = tb.exceptionHandler.getExceptionType();
            if (ex != null) {
                TypeReference tr = (TypeReference) b.internReference(new ImmutableTypeReference(ex));
                tbs.set(i, new BuilderTryBlock(tb.start, tb.end, tr, tb.exceptionHandler.handler));
            }
        }
        return m;
    }

    private static byte[] readFileBytes(File f) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream((int) f.length());
        try (FileInputStream fis = new FileInputStream(f)) {
            byte[] buf = new byte[16384];
            int r;
            while ((r = fis.read(buf)) != -1) {
                bos.write(buf, 0, r);
            }
        }
        return bos.toByteArray();
    }
}
