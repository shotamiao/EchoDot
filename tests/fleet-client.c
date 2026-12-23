// In-process transport substituted with pipes. No credentials or network.
#define main space_original_test
#include "space-client.c"
#undef main
int main(void){
    char code[640],header[300];Wire w={0};
    if(login9("https://devices.shotamiao.online",L"Test!private9.Zebra_37+only","laptop",FALSE,TRUE,code,&w,local)!=200)return 3;
    if(!sign9(&w,"fleet 70 1",header))return 4;
    puts(header);
    if(!sign9(&w,"rule 2 25 e58585e794b5",header))return 5;
    puts(header);return 0;
}
