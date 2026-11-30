# Copyright (C) 2026 XiaoTong6666
# SPDX-License-Identifier: Apache-2.0

# Check the linked module, not just our sources: static dependencies can
# introduce native ELF TLS even when the main target uses emulated TLS.
execute_process(
    COMMAND "${READELF}" --wide --program-headers --relocations "${MODULE}"
    RESULT_VARIABLE result
    OUTPUT_VARIABLE elf
    ERROR_VARIABLE error
)
if(NOT result EQUAL 0)
    message(FATAL_ERROR "Cannot inspect Zygisk ELF TLS: ${error}")
endif()
if(elf MATCHES "(^|
)[ 	]+TLS[ 	]" OR
   elf MATCHES "R_[A-Za-z0-9_]*(TLS|DTPMOD|DTPREL|TPREL|TPOFF|DTPOFF)[A-Za-z0-9_]*")
    message(FATAL_ERROR "Zygisk module contains native ELF TLS: ${MODULE}")
endif()
