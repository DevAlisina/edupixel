cmake_minimum_required(VERSION 3.19...3.31)
set(CMAKE_CONFIGURATION_TYPES Debug Release CACHE STRING "Configurations" FORCE)
project(EduPixelDesktop LANGUAGES C CXX RC)
if(NOT WIN32 OR NOT MSVC OR NOT DEFINED CEF_ROOT)
  message(FATAL_ERROR "Windows MSVC and CEF_ROOT are required")
endif()
# Normalize Windows-native paths before passing them through CEF's historical
# CMake macros, which reparse their arguments and otherwise interpret \a, etc.
file(TO_CMAKE_PATH "${CEF_ROOT}" CEF_ROOT)
set(USE_SANDBOX ON CACHE BOOL "CEF sandbox" FORCE)
set(USE_ATL OFF CACHE BOOL "ATL is not needed" FORCE)
list(APPEND CMAKE_MODULE_PATH "${CEF_ROOT}/cmake")
find_package(CEF REQUIRED)
if(NOT USE_SANDBOX)
  message(FATAL_ERROR "CEF sandbox must be enabled")
endif()
add_subdirectory("${CEF_LIBCEF_DLL_WRAPPER_PATH}" libcef_dll_wrapper)
set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS
  shell/content_binding.js shell/shell.js shell/shell.css shell/edupixel.svg)
file(READ "${CMAKE_CURRENT_SOURCE_DIR}/shell/shell.js" SHELL_SCRIPT)
# Keep each generated C++ string below MSVC's literal size limit.
string(FIND "${SHELL_SCRIPT}" "    function renderMenus()" SHELL_SPLIT)
string(SUBSTRING "${SHELL_SCRIPT}" 0 ${SHELL_SPLIT} SHELL_SCRIPT_HEAD)
string(SUBSTRING "${SHELL_SCRIPT}" ${SHELL_SPLIT} -1 SHELL_SCRIPT_TAIL)
file(READ "${CMAKE_CURRENT_SOURCE_DIR}/shell/content_binding.js" CONTENT_BINDING)
file(READ "${CMAKE_CURRENT_SOURCE_DIR}/shell/shell.css" SHELL_CSS)
file(READ "${CMAKE_CURRENT_SOURCE_DIR}/shell/edupixel.svg" SHELL_LOGO)
configure_file(shell/shell_binding.h.in generated/shell_binding.h @ONLY)

add_executable(EduPixelDesktop WIN32
  src/main.cpp
  src/bridge/javascript_bridge.cpp
  src/window/window_frame.cpp
  src/pdf/pdf_export_service.cpp
  ../branding/EduPixel.rc
)
target_include_directories(EduPixelDesktop PRIVATE "${CMAKE_CURRENT_SOURCE_DIR}/../branding" "${CMAKE_CURRENT_BINARY_DIR}/generated")
target_compile_options(EduPixelDesktop PRIVATE /utf-8)
target_compile_features(EduPixelDesktop PRIVATE cxx_std_17)
SET_CEF_TARGET_OUT_DIR()
SET_EXECUTABLE_TARGET_PROPERTIES(EduPixelDesktop)
set_target_properties(EduPixelDesktop PROPERTIES RUNTIME_OUTPUT_DIRECTORY "${CEF_TARGET_OUT_DIR}")
ADD_LOGICAL_TARGET(libcef_lib "${CEF_LIB_DEBUG}" "${CEF_LIB_RELEASE}")
ADD_LOGICAL_TARGET(cef_sandbox_lib "${CEF_SANDBOX_LIB_DEBUG}" "${CEF_SANDBOX_LIB_RELEASE}")
target_link_libraries(EduPixelDesktop libcef_lib libcef_dll_wrapper ${CEF_STANDARD_LIBS} cef_sandbox_lib ${CEF_SANDBOX_STANDARD_LIBS} shell32 ole32 propsys shlwapi comctl32 uuid advapi32 gdi32 dwmapi)
target_link_options(EduPixelDesktop PRIVATE /SUBSYSTEM:WINDOWS,6.01)
if(PROJECT_ARCH STREQUAL "x86")
  # Match the 0.5 MiB stack documented by the upstream 5414 example.
  target_link_options(EduPixelDesktop PRIVATE /STACK:0x80000)
endif()
ADD_WINDOWS_MANIFEST("${CMAKE_CURRENT_SOURCE_DIR}" EduPixelDesktop exe)
COPY_FILES(EduPixelDesktop "${CEF_BINARY_FILES}" "${CEF_BINARY_DIR}" "${CEF_TARGET_OUT_DIR}")
COPY_FILES(EduPixelDesktop "${CEF_RESOURCE_FILES}" "${CEF_RESOURCE_DIR}" "${CEF_TARGET_OUT_DIR}")
COPY_SINGLE_FILE(EduPixelDesktop "${CEF_ROOT}/LICENSE.txt" "${CEF_TARGET_OUT_DIR}/CEF-LICENSE.txt")
PRINT_CEF_CONFIG()
