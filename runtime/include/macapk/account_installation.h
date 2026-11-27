#pragma once
// Ad-hoc signatures alone cannot distinguish a relocated helper with modified
// sibling jars. Account code and its dependencies must be administrator-owned.
#include <sys/stat.h>
#include <sys/acl.h>
#include <cerrno>
#include <filesystem>
#include <string>
namespace macapk_accounts {
inline constexpr const char* kProtectedInstallation = "/Library/Application Support/Mac.apk/ProtectedAccounts";
inline bool ProtectedNode(const std::filesystem::path& path) {
    struct stat st{};
    if (lstat(path.c_str(), &st) || st.st_uid != 0 || (st.st_mode & 0022)
        || (!S_ISDIR(st.st_mode) && !S_ISREG(st.st_mode))) return false;
    acl_t acl = acl_get_file(path.c_str(), ACL_TYPE_EXTENDED);
    if (!acl) return errno == ENOENT; // macOS uses ENOENT for no extended ACL.
    acl_free(acl);
    return false; // The installer strips all extended ACLs, including empty ones.
}
inline bool ProtectedInstallation(const std::string& executable) {
    namespace fs = std::filesystem;
    const fs::path root(kProtectedInstallation);
    if (executable != (root / "Resources/macapk-accounts").string()) return false;
    for (fs::path p = root; !p.empty(); p = p.parent_path()) {
        if (!ProtectedNode(p)) return false;
        if (p == p.root_path()) break;
    }
    std::error_code error;
    fs::recursive_directory_iterator it(root, fs::directory_options::none, error), end;
    if (error) return false;
    for (; it != end; it.increment(error)) {
        if (error || !ProtectedNode(it->path())) return false;
    }
    return !error;
}
inline bool ProtectedManagerInstallation() {
    namespace fs = std::filesystem;
    const fs::path droidover("/Applications/Droidover.app");
    const fs::path root = fs::exists(droidover) ? droidover : fs::path("/Applications/Mac.apk.app");
    if (!ProtectedNode(root)) return false;
    std::error_code error;
    fs::recursive_directory_iterator it(root, fs::directory_options::none, error), end;
    if (error) return false;
    for (; it != end; it.increment(error)) {
        if (error || !ProtectedNode(it->path())) return false;
    }
    return !error;
}
}
