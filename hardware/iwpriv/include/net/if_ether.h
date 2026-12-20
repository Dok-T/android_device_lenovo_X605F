/* SPDX-License-Identifier: Apache-2.0 */
/*
 * Android 9 bionic has no <net/if_ether.h>, which wireless-tools' iwlib.h
 * includes on bionic. struct ether_addr and the ETHER_* constants are in
 * <net/ethernet.h>.
 */
#ifndef X605F_NET_IF_ETHER_H
#define X605F_NET_IF_ETHER_H
#include <net/ethernet.h>
#endif
