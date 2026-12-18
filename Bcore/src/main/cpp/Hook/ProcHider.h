#pragma once
#include <string>
#include <cstddef>
#include <cstdio>
#include <sys/stat.h>

namespace ProcHider {

enum class ProcType {
    MAPS,
    STATUS,
    CMDLINE
};

void init();

void addHiddenPattern(const std::string& pattern);
void setFakeProcessName(const std::string& name);
void setFakeCmdline(const std::string& name);

void markAsProcFd(int fd, ProcType type);
bool getProcType(int fd, ProcType& out);

void markAsProcFile(FILE* f, ProcType type);
bool getProcFileType(FILE* f, ProcType& out);

size_t filterMapsBuffer(char* buf, size_t len);
size_t filterStatusBuffer(char* buf, size_t len);
size_t filterCmdlineBuffer(char* buf, size_t len);

void clearFdState(int fd);
void clearFileState(FILE* f);

}