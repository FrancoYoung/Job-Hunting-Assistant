package com.jobassistant.modules.resume.service.render;

import com.jobassistant.modules.resume.api.v1.ResumeDocument;
import java.io.*;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.*;

/** Same narrow PNG policy as the isolated compiler; reject metadata, extra chunks and decompression bombs. */
public final class PhotoBytes {
    public static final int MAX_BYTES=2*1024*1024;
    private PhotoBytes(){}
    public static void validate(ResumeDocument.Photo reference,byte[] data){
        if(reference==null){if(data!=null)throw new RenderException("INVALID_PHOTO");return;}
        if(data==null)throw new RenderException("PHOTO_MISSING");
        try {
            if(data.length>MAX_BYTES||data.length<57||!HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data)).equals(reference.sha256()))throw new IOException();
            var b=ByteBuffer.wrap(data);if(b.getLong()!=0x89504e470d0a1a0aL)throw new IOException();
            int stage=0,channels=0;var compressed=new ByteArrayOutputStream();
            while(b.remaining()>=12){
                int n=b.getInt();if(n<0||n>b.remaining()-8)throw new IOException();
                byte[] kind=new byte[4];b.get(kind);byte[] bytes=new byte[n];b.get(bytes);long crc=Integer.toUnsignedLong(b.getInt());
                var check=new CRC32();check.update(kind);check.update(bytes);if(check.getValue()!=crc)throw new IOException();
                String type=new String(kind,java.nio.charset.StandardCharsets.US_ASCII);
                if(type.equals("IHDR")&&stage==0){
                    if(n!=13)throw new IOException();var header=ByteBuffer.wrap(bytes);
                    if(header.getInt()!=reference.widthPx()||header.getInt()!=reference.heightPx()||header.get()!=8)throw new IOException();
                    int color=header.get();channels=color==2?3:color==6?4:0;
                    if(channels==0||header.get()!=0||header.get()!=0||header.get()!=0)throw new IOException();stage=1;
                }else if(type.equals("IDAT")&&(stage==1||stage==2)){compressed.writeBytes(bytes);stage=2;}
                else if(type.equals("IEND")&&stage==2&&n==0&&b.remaining()==0){stage=3;break;}
                else throw new IOException();
            }
            if(stage!=3)throw new IOException();
            int stride=1+channels*reference.widthPx(),expected=stride*reference.heightPx();
            var inflater=new Inflater();
            try {
                inflater.setInput(compressed.toByteArray());byte[] raw=new byte[expected+1];int count=0;
                while(!inflater.finished()&&count<raw.length){int n=inflater.inflate(raw,count,raw.length-count);if(n==0)break;count+=n;}
                if(count!=expected||!inflater.finished()||inflater.getRemaining()!=0)throw new IOException();
                for(int row=0;row<reference.heightPx();row++)if(Byte.toUnsignedInt(raw[row*stride])>4)throw new IOException();
            }finally{inflater.end();}
        }catch(Exception invalid){throw new RenderException("INVALID_PHOTO");}
    }
}
