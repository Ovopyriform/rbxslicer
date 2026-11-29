cmake_minimum_required(VERSION 3.20)
project(step2mesh CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

find_package(OpenCASCADE REQUIRED CONFIG)

add_executable(step2mesh step2mesh.cpp)
target_link_libraries(step2mesh PRIVATE
	TKDESTEP
	TKXCAF
	TKLCAF
	TKCDF
	TKMesh
	TKBRep
	TKTopAlgo
	TKG3d
	TKMath
	TKernel)
