#pragma once
#include <string>
#include <vector>
namespace macapk {
// 0 = legacy process (cannot get protected accounts), 1 = authenticated isolated
// launch, 2 = Dock reopen delegated to the manager (caller exits),
// -1 = invalid/unavailable protected session. Delegation never loads guest code.
int PrepareIsolatedGuest(int argc, char** argv, std::vector<std::string>& arguments);
const std::string& IsolatedBinaryRoot();
const std::string& IsolatedHome();
}
