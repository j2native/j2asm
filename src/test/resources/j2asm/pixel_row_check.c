/* Calls pixel_row, written by NativeFiles, the way a C program does, and compares it with the same arithmetic in C. */
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include "pixel_row.h"

static int held(int x) { return x < 0 ? 0 : x > 255 ? 255 : x; }

int main(void) {
	static uint8_t y[400], u[200], v[200], out[1600 + 64];
	for (int n = 0; n <= 200; n++) {
		for (int i = 0; i < 2 * n; i++) y[i] = (uint8_t) rand();
		for (int i = 0; i < n; i++) { u[i] = (uint8_t) rand(); v[i] = (uint8_t) rand(); }
		memset(out, 0x5A, sizeof out);
		pixel_row((const short*) y, (const signed char*) u, (const signed char*) v, (long long*) (out + 32), n);
		for (int i = 0; i < (int) sizeof out; i++) {
			int at = i - 32, want = 0x5A;
			if (at >= 0 && at < 8 * n) {
				int p = at / 4, c = (y[p] - 16) * 298, d = u[p / 2] - 128, e = v[p / 2] - 128;
				want = at % 4 == 0 ? held((c + 541 * d + 128) >> 8) : at % 4 == 1 ? held((c - 55 * d - 136 * e + 128) >> 8) : at % 4 == 2 ? held((c + 459 * e + 128) >> 8) : 255;
			}
			if (out[i] != want) { printf("n=%d, byte %d is %d and should be %d\n", n, at, out[i], want); return 1; }
		}
	}
	return 0;
}
