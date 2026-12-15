cmake_minimum_required(VERSION 3.22)
project(AirMicHostTests LANGUAGES CXX)

find_package(Threads REQUIRED)
add_executable(audio_test audio_test.cpp)
target_compile_features(audio_test PRIVATE cxx_std_17)
target_include_directories(audio_test PRIVATE ../../engine/src/main/cpp)
target_link_libraries(audio_test PRIVATE Threads::Threads)

# The checks use assert(), including for queue operations. Keep them active in Release.
if(MSVC)
    target_compile_options(audio_test PRIVATE /UNDEBUG)
else()
    target_compile_options(audio_test PRIVATE -UNDEBUG)
endif()

enable_testing()
add_test(NAME audio_basics COMMAND audio_test)
add_test(NAME audio_drift_4h COMMAND audio_test 14400 150 0 0 6000 0 0)
add_test(NAME audio_network_outage COMMAND audio_test 120 100 100 4000 6000 50 320000)
set_tests_properties(audio_drift_4h PROPERTIES LABELS "simulation")
