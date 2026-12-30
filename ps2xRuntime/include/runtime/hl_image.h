#pragma once
// NSUN5: the disc image, read in place (src/lib/hl_image.cpp).
#include <cstddef>
#include <cstdint>
#include <cstdio>
#include <string>

bool hlImageOpen(const std::string &path);
bool hlImageActive();
bool hlImageIs(const std::string &path);
uint64_t hlImageSize();
int hlImageDup();
bool hlImageRead(uint64_t offset, void *dst, size_t bytes);
// a path on the disc ("DATA/DATA.CVM;1"), in the image's own directory: its first sector and size
bool hlImageResolve(const std::string &guestPath, uint32_t &lbn, uint32_t &size);
// the same file as a read-only stream of its own; null if the disc does not have it
std::FILE *hlImageOpenFile(const std::string &guestPath, uint64_t *sizeOut);
