import os

from conan import ConanFile
from conan.tools.cmake import CMakeToolchain
from conan.tools.files import copy


class Step2MeshConan(ConanFile):
    """Dependencies of the step2mesh helper. BuildOcct.java runs conan install + cmake on this."""

    settings = "os", "arch", "compiler", "build_type"
    generators = "CMakeDeps"
    default_options = {
        # Static throughout, so the helper is one self-contained executable with nothing to relocate.
        "opencascade/*:shared": False,
        # No visualisation: the helper only reads STEP and triangulates it.
        "opencascade/*:with_opengl": False,
        "opencascade/*:with_tk": False,
    }

    def requirements(self):
        # The module's own <version> in pom.xml is passed in, so the two cannot drift apart.
        self.requires("opencascade/" + self.conf.get("user.rbxslicer:occt_version", check_type=str))

    def generate(self):
        toolchain = CMakeToolchain(self)
        # Otherwise conan writes a CMakeUserPresets.json into the source tree.
        toolchain.user_presets_path = False
        toolchain.generate()
        # Everything is statically linked into the helper, so every dependency's licence ships with it.
        for dependency in self.dependencies.host.values():
            copy(self, "*", src=os.path.join(dependency.package_folder, "licenses"),
                 dst=os.path.join(self.generators_folder, "licenses", str(dependency.ref.name)))
